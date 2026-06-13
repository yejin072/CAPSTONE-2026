from flask import Flask, request, Response
import json
import tempfile
import requests
import os

app = Flask(__name__)

OPENAI_API_KEY = os.getenv("OPENAI_API_KEY")


@app.route("/", methods=["GET"])
def health():
    return "STT server running (Whisper)", 200


@app.route("/stt", methods=["POST"])
def stt():
    try:
        if "file" not in request.files:
            return Response(
                json.dumps({"error": "no file"}, ensure_ascii=False),
                mimetype="application/json"
            )

        file = request.files["file"]

        # 임시 파일 저장
        with tempfile.NamedTemporaryFile(suffix=".m4a", delete=False) as f:
            f.write(file.read())
            audio_path = f.name

        # Whisper API 호출
        with open(audio_path, "rb") as audio_file:
            response = requests.post(
                "https://api.openai.com/v1/audio/transcriptions",
                headers={
                    "Authorization": f"Bearer {OPENAI_API_KEY}"
                },
                files={
                    "file": audio_file,
                    "model": (None, "whisper-1")
                }
            )

        result = response.json()

        # 에러 처리
        if response.status_code != 200:
            return Response(
                json.dumps({"error": result}, ensure_ascii=False),
                mimetype="application/json"
            )

        text = result.get("text", "")

        return Response(
            json.dumps({"text": text}, ensure_ascii=False),
            mimetype="application/json"
        )

    except Exception as e:
        return Response(
            json.dumps({"error": str(e)}, ensure_ascii=False),
            mimetype="application/json"
        )


if __name__ == "__main__":
    app.run(host="0.0.0.0", port=8080)