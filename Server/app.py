from flask import Flask, request, jsonify
import tempfile
import subprocess
import os
import requests
import json
from datetime import date
from pathlib import Path
# !!! 아래 두줄은 로컬 테스트용 !!! 깃헙 올릴땐 주석처리. 안그럼 오류
# from dotenv import load_dotenv

# load_dotenv()

app = Flask(__name__)
app.json.ensure_ascii = False

OPENAI_API_KEY = os.getenv("OPENAI_API_KEY")
MINDLOGIC_API_KEY = os.getenv("MINDLOGIC_API_KEY")

PROMPT_PATH = Path(__file__).parent / "medical_summary_prompt.txt"
with open(PROMPT_PATH, "r", encoding="utf-8") as file:
    PROMPT_TEMPLATE = file.read()

def convert_to_wav(input_path, output_path):
    subprocess.run([
        "ffmpeg",
        "-y",
        "-i", input_path,
        "-ar", "16000",
        "-ac", "1",
        output_path
    ], check=True)

def call_stt(file_path):
    url = "https://api.openai.com/v1/audio/transcriptions"

    with open(file_path, "rb") as f:
        response = requests.post(
            url,
            headers={
                "Authorization": f"Bearer {OPENAI_API_KEY}"
            },
            files={
                "file": f
            },
            data = {
                "model": (None, "gpt-4o-mini-transcribe")
            },
            timeout = 120
        )

    return response.json()

def analyze_text(text):
    url = "https://factchat-cloud.mindlogic.ai/v1/gateway/chat/completions/"

    headers = {
        "Authorization": f"Bearer {MINDLOGIC_API_KEY}",
        "Content-Type": "application/json"
    }

    today = date.today().isoformat()

    prompt = (
        f"기준일: {today}\n\n"
        + PROMPT_TEMPLATE
    )

    data = {
        "model": "gpt-5.4",
        "messages": [
            {"role": "system", "content": prompt},
            {"role": "user", "content": text}
        ]
    }

    response = requests.post(url, headers=headers, json=data, timeout=120)

    result = response.json()

    if "choices" not in result:
        return {
            "error": "GPT API failed",
            "raw": result
        }
    
    content = result["choices"][0]["message"]["content"].strip()

    if content.startswith("```"):
        content = content.replace("```json", "").replace("```", "").strip()

    content = content.strip()

    try:
        return json.loads(content)
    except:
        return {
            "error": "JSON parsing failed",
            "raw": content
        }


@app.route("/stt", methods=["POST"])

def stt():   

    if "file" not in request.files:
        return jsonify({"error": "no file"}), 400

    file = request.files["file"]

    # 임시 저장
    with tempfile.TemporaryDirectory() as tmpdir:
        input_path = os.path.join(tmpdir, "input_audio")
        wav_path = os.path.join(tmpdir, "audio.wav")

        file.save(input_path)

        try:
            # 1. wav 변환
            convert_to_wav(input_path, wav_path)

            # 2. STT 호출
            result = call_stt(wav_path)

            if "text" not in result:
                return jsonify({
                    "error": "STT failed",
                    "detail": result
                }), 500
            
            text = result["text"]

            analyzed = analyze_text(text)

            return jsonify({
                "transcript": text,
                "analysis": analyzed
            })

        except subprocess.CalledProcessError:
            return jsonify({"error": "ffmpeg convert failed"}), 500
        except Exception as e:
            return jsonify({"error": str(e)}), 500


if __name__ == "__main__":
    app.run(host="0.0.0.0", port=8080)