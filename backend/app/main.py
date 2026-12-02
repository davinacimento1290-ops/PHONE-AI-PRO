import base64
import binascii
import httpx
from typing import Literal

from fastapi import FastAPI, HTTPException
from pydantic import BaseModel, Field

from .model_adapter import generate_reply, ModelNotConfigured
from .agent_planner import plan_agent_task
from .settings import settings

app = FastAPI(title="PHONE AI PRO API", version="0.3.0")


class ChatTurn(BaseModel):
    role: Literal["user", "assistant"]
    content: str = Field(min_length=1, max_length=12000)


class MessageRequest(BaseModel):
    message: str = Field(min_length=1, max_length=12000)
    history: list[ChatTurn] = Field(default_factory=list, max_length=20)
    provider: Literal["gemini", "openrouter"] = "gemini"


class MessageResponse(BaseModel):
    reply: str

class AgentPlanStep(BaseModel):
    action: Literal["open_app", "go_home", "go_back", "tap", "type_text", "submit_search", "scroll",
                    "swipe", "pinch", "rotate", "two_finger_swipe"]
    reason: str = Field(max_length=120)
    app_name: str | None = Field(default=None, max_length=80)
    target: str | None = Field(default=None, max_length=120)
    text: str | None = Field(default=None, max_length=200)
    direction: Literal["up", "down"] | None = None
    element_index: int | None = Field(default=None, ge=1, le=180)
    x1: int | None = Field(default=None, ge=0, le=10000)
    y1: int | None = Field(default=None, ge=0, le=10000)
    x2: int | None = Field(default=None, ge=0, le=10000)
    y2: int | None = Field(default=None, ge=0, le=10000)
    center_x: int | None = Field(default=None, ge=0, le=10000)
    center_y: int | None = Field(default=None, ge=0, le=10000)
    zoom_in: bool | None = None
    degrees: int | None = Field(default=None, ge=-180, le=180)
    duration_ms: int = Field(default=350, ge=120, le=1800)


class AgentPlanRequest(BaseModel):
    message: str = Field(min_length=1, max_length=4000)
    provider: Literal["gemini", "openrouter"] = "gemini"
    screen_context: str = Field(default="", max_length=10000)
    completed_steps: list[str] = Field(default_factory=list, max_length=15)
    continuation: bool = False
    screen_image_base64: str | None = Field(default=None, max_length=2_000_000)


class AgentPlanResponse(BaseModel):
    steps: list[AgentPlanStep] = Field(max_length=1)


@app.get("/health")
async def health():
    return {"status": "ok", "service": "phone-ai-pro-api"}


@app.post("/v1/assistant/message", response_model=MessageResponse)
async def assistant_message(body: MessageRequest):
    message = body.message.strip()
    if not message:
        raise HTTPException(status_code=422, detail="A mensagem não pode estar vazia.")
    if len(message) > settings.max_message_chars:
        raise HTTPException(status_code=413, detail="Mensagem excede o limite permitido.")
    history = [{"role": turn.role, "content": turn.content} for turn in body.history]
    try:
        reply = await generate_reply(message, history, body.provider)
        return MessageResponse(reply=reply)
    except ModelNotConfigured as exc:
        raise HTTPException(status_code=503, detail=str(exc))
    except httpx.TimeoutException:
        raise HTTPException(status_code=504, detail="Tempo limite do provedor de IA excedido.")
    except httpx.HTTPStatusError as exc:
        raise HTTPException(status_code=502, detail="O provedor de IA não conseguiu processar a solicitação.") from exc
    except httpx.HTTPError as exc:
        raise HTTPException(status_code=502, detail="Falha de conexão com o provedor de IA.") from exc
    except RuntimeError as exc:
        raise HTTPException(status_code=502, detail=str(exc))


@app.post("/v1/agent/plan", response_model=AgentPlanResponse, response_model_exclude_none=True)
async def agent_plan(body: AgentPlanRequest):
    image_data = body.screen_image_base64
    if image_data:
        try:
            decoded = base64.b64decode(image_data, validate=True)
        except (binascii.Error, ValueError) as exc:
            raise HTTPException(status_code=422, detail="A captura visual não está em base64 válido.") from exc
        if len(decoded) > 1_500_000 or not decoded.startswith(b"\xff\xd8\xff"):
            raise HTTPException(status_code=422, detail="A captura deve ser JPEG válido de até 1,5 MB.")
    try:
        plan = await plan_agent_task(
            body.message.strip(),
            body.provider,
            body.screen_context,
            body.completed_steps,
            body.continuation,
            image_data,
        )
        return AgentPlanResponse(**plan)
    except httpx.TimeoutException:
        raise HTTPException(status_code=504, detail="Tempo limite do planejador excedido.")
    except httpx.HTTPStatusError as exc:
        raise HTTPException(status_code=502, detail="O provedor de IA não conseguiu planejar a tarefa.") from exc
    except httpx.HTTPError as exc:
        raise HTTPException(status_code=502, detail="Falha de conexão com o planejador.") from exc
    except (RuntimeError, ValueError, KeyError, IndexError, TypeError) as exc:
        raise HTTPException(status_code=502, detail=str(exc) or "Não foi possível criar um plano seguro.")
