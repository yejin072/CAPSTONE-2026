from flask import Flask, request, jsonify
import tempfile
import subprocess
import os
import requests
import json

app = Flask(__name__)

OPENAI_API_KEY = os.getenv("OPENAI_API_KEY")
MINDLOGIC_API_KEY = os.getenv("MINDLOGIC_API_KEY")

def convert_to_wav(input_path, output_path):
    subprocess.run([
        "ffmpeg",
        "-y",
        "-i", input_path,
        "-ar", "16000",
        "-ac", "1",
        output_path
    ], 
    stdout=subprocess.DEVNULL,
    stderr=subprocess.DEVNULL,
    check=True)

def call_stt(file_path):
    url = "https://api.openai.com/v1/audio/transcriptions"

    with open(file_path, "rb") as f:
        response = requests.post(
            url,
            headers={
                "Authorization": f"Bearer {OPENAI_API_KEY}"
            },
            files={
                "file": f,
                "model": (None, "gpt-4o-mini-transcribe")
            }
        )

    return response.json()

def analyze_text(text):
    print('MINDLOGIC KEY:', repr(MINDLOGIC_API_KEY))
    print('KEY LENGTH:', len(MINDLOGIC_API_KEY) if MINDLOGIC_API_KEY else None)
    url = "https://factchat-cloud.mindlogic.ai/v1/gateway/chat/completions/"

    headers = {
        "Authorization": f"Bearer {MINDLOGIC_API_KEY}",
        "Content-Type": "application/json"
    }

    prompt = f"""
        다음은 병원 진료 대화이다.

        반드시 아래 JSON 형식으로만 출력하라.
        설명, 문장, 말 붙이지 말고 JSON만 출력.

        {{
        "lab_results": "",
        "lifestyle": "",
        "doctor_advice": "",
        "next_visit": "",
        "summary": "",
        "summary_text": ""
        }}

        설명:
        - lab_results: 검사 결과 간단히
        - lifestyle: 생활 관리/습관 관련 내용
        - doctor_advice: 의사의 핵심 조언
        - next_visit: 다음 방문/진료 계획
        - summary: 위 내용을 요약하되 핵심만 요약. 불필요한 설명과 반복 표현은 제거.
        - summary_text: 환자에게 보여줄 자연스러운 설명

        [규칙]
        - 원문을 그대로 반복하지 말 것
        - 반드시 압축해서 표현
        - 정보가 없으면 "없음"으로 작성

        대화:
        {text}
        """

    data = {
        "model": "gpt-5.4",
        "messages": [
            {"role": "user", "content": prompt}
        ]
    }

    response = requests.post(url, headers=headers, json=data)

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
        input_path = os.path.join(tmpdir, file.filename)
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

            # 서버 로그 확인용 코드 시작 [나중에 삭제] =================
            print("===== STT TEXT =====")
            print(repr(text))
            
            print("===== GPT RESULT =====")
            print(analyzed)
            # 서버 로그 확인용 코드 끝 ========================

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