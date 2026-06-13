# whisper api 테스트하는 코드입니다.
# 2026/06/13 정상 작동 확인

import requests

url = "https://capstone-2026-351334956720.asia-northeast3.run.app/stt"

files = {
    'file': open('test2.m4a', 'rb')
}

response = requests.post(url, files=files)

print(response.json())