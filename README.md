# 💊 CareMate

### 진료 기록부터 복약 관리까지, 건강관리를 하나로 연결하는 애플리케이션

</br></br>

## 📅 프로젝트 기간

- **2026.03 ~ 2026.12**
</br></br></br>
## 🔎 목차
1. [🎯 프로젝트 소개](#-프로젝트-소개)
2. [⭐ 주요 기능](#-주요-기능)
3. [📝 프로젝트 산출물](#-프로젝트-산출물)
4. [🛠 기술 스택](#-기술-스택)
5. [📱 서비스 화면](#-서비스-화면)
6. [📁 프로젝트 구조](#-프로젝트-구조)
7. [👥 팀원 소개](#-팀원-소개)
</br></br></br>
## 🎯 프로젝트 소개

**CareMate**는 노인, 다제복용자 등 체계적인 건강관리가 필요한 사용자를 위한 AI 기반 통합 건강관리 애플리케이션입니다.

병원 진료 후에는 진료 내용을 기억하고 정리하는 데 어려움이 있으며, 여러 종류의 약을 복용하는 경우 의약품별 복용법과 주의사항, 의약품 간 상호작용 및 중복 성분을 파악하기 어렵다는 문제가 있습니다.

CareMate는 이러한 불편함을 해결하기 위해 AI 기반 진료 내용 요약 기능과 약봉투 OCR 인식 기능을 제공합니다. 진료 내용을 간편하게 요약하고, 약봉투를 촬영하면 OCR 기술로 의약품 정보를 인식합니다. 이후 공공 의약품 데이터와 AI를 활용하여 의약품별 복용 정보와 주의사항, 사용자 정보를 고려한 맞춤형 복약 안내를 제공함으로써 진료부터 복약까지 이어지는 체계적인 건강관리를 지원합니다.

**주요 목표**

- AI 진료 요약을 통한 진료 내용 이해 및 복기 지원
- 약봉투 촬영을 통한 간편한 의약품 등록, AI 분석을 통한 개인 맞춤형 복약 안내 제공
- 복약 알람과 통계를 통한 지속적인 복약 관리 및 건강 습관 형성
</br></br></br>
## ⭐ 주요 기능

### 1. 📸 약봉투 OCR 인식

약봉투를 촬영하면 OCR 기술을 통해 의약품 정보를 자동으로 인식합니다.

- 약봉투 이미지 촬영 및 업로드
- OCR 기반 의약품명 추출
- 인식된 의약품 복용 정보 확인 및 등록

### 2. 💊 AI 복약 안내

인식된 의약품 정보를 기반으로 AI가 복약 관련 정보를 분석하고 설명합니다.

- 의약품 효능 및 효과 안내
- 용법 및 용량 정보 제공
- 기존 복용약과 중복 성분, 복용 시 주의사항 안내
</br></br></br>
## 📝 프로젝트 산출물

### 시스템 아키텍처
![architecture](readme_images/architecture.jpeg)
</br></br>
### ERD
![ERD](readme_images/CareMate%20DB.png)
</br></br></br>
## 🛠 기술 스택

### Android

![Kotlin](https://img.shields.io/badge/Kotlin-7F52FF?style=for-the-badge&logo=kotlin&logoColor=white)
![Android Studio](https://img.shields.io/badge/Android%20Studio-3DDC84?style=for-the-badge&logo=androidstudio&logoColor=white)

### Backend

![Python](https://img.shields.io/badge/Python-3776AB?style=for-the-badge&logo=python&logoColor=white)
![Flask](https://img.shields.io/badge/Flask-000000?style=for-the-badge&logo=flask&logoColor=white)

### AI / OCR

![ChatGPT](https://img.shields.io/badge/chatGPT-74aa9c?style=for-the-badge&logo=openai&logoColor=white)
![PaddleOCR](https://img.shields.io/badge/PaddleOCR-0062B0?style=for-the-badge)

### Database

![Firebase](https://img.shields.io/badge/Firebase-FFCA28?style=for-the-badge&logo=firebase&logoColor=black)
![SQLite](https://img.shields.io/badge/SQLite-003B57?style=for-the-badge&logo=sqlite&logoColor=white)

### Deployment

![Google Cloud](https://img.shields.io/badge/Google%20Cloud-4285F4?style=for-the-badge&logo=googlecloud&logoColor=white)
![Docker](https://img.shields.io/badge/Docker-2496ED?style=for-the-badge&logo=docker&logoColor=white)

### Collaboration

![GitHub](https://img.shields.io/badge/GitHub-181717?style=for-the-badge&logo=github&logoColor=white)
![Google Drive](https://img.shields.io/badge/Google%20Drive-4285F4?style=for-the-badge&logo=googledrive&logoColor=white)
</br></br></br>
## 📱 서비스 화면

### 로그인
![app_login](readme_images/app1.png)
### 약봉투 OCR 인식
<img src="readme_images/OCR.gif" width="300">
### 복약 주의사항 안내
![app_precautions](readme_images/복약주의사항안내.gif)
<img src="readme_images/복약주의사항안내.gif" width="300">
### AI 상담 녹음 & 요약
<img src="readme_images/AI상담요약.gif" width="300">
### 캘린더
<img src="readme_images/캘린더.gif" width="300">
### 복용률 확인
<img src="readme_images/복용률상세.gif" width="300">
### 보호자 연결 (아이디)
<img src="readme_images/보호자연결.gif" width="300">
### 보호자 화면
<img src="readme_images/보호자.gif" width="300">

</br></br></br>
## 📁 프로젝트 구조
```jsx
📂CAPSTONE-2026/
│
├── Appname/                         # Android 앱
│   └── app/src/main/
│       ├── java/com/example/myapplication/
│       │   ├── alarm/               # 알람 기능
│       │   ├── consultation/        # 상담 기록
│       │   ├── guardian/            # 보호자 기능
│       │   ├── medicine/            # 약 관리
│       │   ├── ocr/                 # OCR 화면 및 처리
│       │   ├── schedule/            # 일정 관리
│       │   ├── home/                # 홈 화면
│       │   ├── auth/                # 로그인 및 인증
│       │   ├── network/             # API 통신
│       │   ├── model/               # 데이터 모델
│       │   ├── service/             # 백그라운드 서비스
│       │   └── common/              # 공통 기능
│       │
│       └── res/
│           ├── anim/
│           ├── drawable/
│           ├── layout/
│           ├── mipmap-*/
│           ├── values/
│           └── xml/
│
├── Server/                          # Python 서버
│   ├── app.py
│   ├── requirements.txt
│   ├── Dockerfile
│   ├── prompts/
│   │   └── medical_summary_prompt.txt
│   │
│   ├── ocr/
│   │   ├── models/
│   │   ├── detection/
│   │   ├── processing/
│   │   ├── dur/
│   │   └── data/
│   │
│   └── docs/
│       ├── JSON 구조 명세서.docx
│       └── DUR_DATA_DESIGN.md
│
├── CareMateMailer/
│   ├── index.js
│   └── package.json
│
├── readme_images/
│
├── cloudbuild.yaml
├── README.md
└── .gitignore
```
</br></br></br>
## 👥 팀원 소개

| Name | Role | Responsibilities |
| --- | --- | --- |
| 김예진 | PM, BackEnd | 일정 관리, AI 복약 안내 기능 개발, OCR 구현 |
| 우혜린 | Frontend | UI/UX 설계, Android 앱 화면 구현 |
| 한지혜 | BackEnd | Database 설계 및 구축, 알람 및 통계 기능 구현 |
