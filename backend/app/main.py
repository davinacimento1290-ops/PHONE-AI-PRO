import httpx
from fastapi import FastAPI, HTTPException
from pydantic import BaseModel, Field
from .model_adapter import generate_reply, ModelNotConfigured
from .settings import settings

app = FastAPI(title="PHONE AI PRO API", version="0.1.0")

class MessageRequest(BaseModel):
    message: str = Field(min_length=1)

class MessageResponse(BaseModel):
    reply: str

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
    try:
        return MessageResponse(reply=await generate_reply(message))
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
