"""Aria backend: serves the web app and the AI chat endpoint.

The app starts with no secrets at all. Without GEMINI_API_KEY it still shows
its main screen, and chat replies say that the key is not set.
"""
import hmac
import logging
import os
import uuid
from pathlib import Path

from fastapi import FastAPI, Header, HTTPException
from fastapi.responses import FileResponse
from fastapi.staticfiles import StaticFiles
from google import genai
from google.genai import types
from pydantic import BaseModel

from prompt import system

log = logging.getLogger("aria")
GEMINI_KEY = os.getenv("GEMINI_API_KEY", "").strip()
MODEL = os.getenv("GEMINI_MODEL", "gemini-flash-latest")
APP_TOKEN = os.getenv("APP_TOKEN", "").strip()
STATIC_DIR = Path(__file__).parent / "static"

client = genai.Client(api_key=GEMINI_KEY) if GEMINI_KEY else None

app = FastAPI(title="Aria")
app.mount("/static", StaticFiles(directory=STATIC_DIR), name="static")


def fn(name, desc, props, req):
    return types.FunctionDeclaration(
        name=name, description=desc,
        parameters={"type": "OBJECT", "properties": props, "required": req})

S, I = {"type": "STRING"}, {"type": "INTEGER"}
TOOLS = [types.Tool(function_declarations=[
    fn("open_app", "Open an installed app by name.", {"name": S}, ["name"]),
    fn("web_search", "Search the web in the browser.", {"query": S}, ["query"]),
    fn("set_alarm", "Alarm/reminder at a clock time within the next 24 hours.",
       {"hour": I, "minute": I, "label": S}, ["hour", "minute"]),
    fn("create_calendar_event", "Calendar event/reminder. Local time YYYY-MM-DDTHH:MM.",
       {"title": S, "start": S, "end": S}, ["title", "start"]),
    fn("draft_message", "Prepare a message to a contact; the user confirms before it goes out.",
       {"recipient": S, "text": S, "app": {"type": "STRING", "enum": ["sms", "whatsapp"]}},
       ["recipient", "text"]),
    fn("share_text", "Open the share sheet with text.", {"text": S}, ["text"]),
    fn("copy_text", "Copy text to the clipboard.", {"text": S}, ["text"]),
])]


class Msg(BaseModel):
    role: str
    text: str


class ChatIn(BaseModel):
    messages: list[Msg]
    screen_text: str | None = None
    language: str = "en-IN"
    now: str = ""


@app.get("/", include_in_schema=False)
def home():
    return FileResponse(STATIC_DIR / "index.html")


@app.get("/health")
def health():
    return {"status": "ok", "ai_ready": client is not None}


@app.post("/chat")
def chat(b: ChatIn, authorization: str = Header("")):
    if APP_TOKEN and not hmac.compare_digest(authorization, f"Bearer {APP_TOKEN}"):
        raise HTTPException(401, "Wrong app token")
    if not b.messages:
        raise HTTPException(400, "No message")
    if client is None:
        return {"reply": "Key not set. Add GEMINI_API_KEY to your .env file to get AI replies.",
                "actions": []}

    contents = []
    last = len(b.messages) - 1
    for i, m in enumerate(b.messages):
        text = m.text
        if i == last and m.role == "user" and b.screen_text:
            text = f"<screen>\n{b.screen_text[:8000]}\n</screen>\n\n{text}"
        contents.append(types.Content(
            role="user" if m.role == "user" else "model",
            parts=[types.Part(text=text)]))

    try:
        r = client.models.generate_content(
            model=MODEL, contents=contents,
            config=types.GenerateContentConfig(
                system_instruction=system(b.language, b.now), tools=TOOLS))
    except Exception:
        log.exception("Gemini call failed")
        raise HTTPException(502, "The AI service did not answer. Check your key and quota.")

    text, actions = "", []
    cand = r.candidates[0] if r.candidates else None
    parts = cand.content.parts if cand and cand.content and cand.content.parts else []
    for p in parts:
        if p.text:
            text += p.text
        if p.function_call:
            actions.append({"id": uuid.uuid4().hex, "name": p.function_call.name,
                            "args": dict(p.function_call.args or {})})
    return {"reply": text or "Okay.", "actions": actions}
