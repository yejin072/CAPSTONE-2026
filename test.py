# 클라이언트 역할(POST 송신) 테스트 파일

import requests

url = "https://capstone-2026-351334956720.asia-northeast3.run.app/stt"


files = {
    'file': open('test5.m4a', 'rb')
}

response = requests.post(url, files=files)

print(response.status_code)
print(response.json())