# Aria: voice-first AI assistant

Aria listens, answers, and prepares actions such as alarms, calendar events and messages. It runs as a web app (with voice input in Chrome or Edge) and as a native Android app.

## Run with Docker (one command)

1. Install Docker Desktop.
2. Optional: copy `.env.example` to `.env` and add your `GEMINI_API_KEY`. Without it, the app still runs and shows "Key not set" in its status.
3. From this folder, run:

```
docker compose up --build
```

4. Open http://localhost:3000

## Run without Docker

```
cd backend
pip install -r requirements.txt
uvicorn main_gemini:app --port 3000
```

## Android app

The `android/` folder holds the Kotlin app. Point its Settings at your backend's address and set the same `APP_TOKEN`.

## Notes

- Voice input in the browser needs Chrome or Edge and works on http://localhost.
- Never commit `.env`; it is listed in `.gitignore`.
