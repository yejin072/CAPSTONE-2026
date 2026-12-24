# DUR / RAG 데이터 구조 설계 (초안)

## 설계 목표

- 기존 `Server/ocr/drug_data.json`은 수정하지 않는다.
- DUR 규칙 데이터 수십만 건을 Flask 시작 시 Python 리스트/딕셔너리로 전부 올리지 않는다.
- DUR 판정은 SQLite의 인덱스 조회와 명시적인 규칙 코드로 수행한다.
- 설명 문장 검색만 별도의 RAG 인덱스(FAISS 후보)로 수행한다.
- SQLite는 별도 DB 서버가 아니라 배포 이미지에 포함되는 읽기 전용 파일로 사용한다.

## 현재 코드에서 고려한 사항

`Server/app.py`는 시작 시 `MedicinePostProcessor(DRUG_DATA_PATH)`를 생성한다. `Server/ocr/postprocessing.py`의 `_load_drug_database()`는 기존 JSON 전체를 읽고 정규화한 품목 목록을 메모리에 보관한다. OCR 약품명 매칭은 해당 목록을 순회한다.

따라서 DUR 데이터를 이 목록과 같은 방식으로 추가 적재하지 않는다. 현재 OCR 후처리 방식은 이 설계에서 변경하지 않는다.

## 디렉터리 구성 목표

```text
Server/
└── ocr/
    ├── drug_data.json              # 기존 파일, 수정 금지
    ├── easy_drug_data.json         # e약은요 API 결과
    ├── dur.db                      # DUR 조회용 SQLite 파일
    └── rag/
        ├── drug.index              # 오프라인 생성 FAISS 인덱스
        └── drug_metadata.json      # 벡터 ID와 품목/필드/청크 연결 정보
```

실제 원본 API 응답 보관 방식과 배포 이미지에 포함할 파일은 전체 수집 전 용량을 확인한 뒤 확정한다.

## 데이터 저장 책임

| 데이터 | 저장 위치 | 용도 |
|---|---|---|
| 기본 품목명/품목코드 | 기존 `drug_data.json` | OCR 후보 매칭 |
| e약은요 설명 | `easy_drug_data.json` | RAG 문서 원본 |
| DUR 8종 규칙 | `dur.db`의 `dur_rules` | 코드 기반 판정 |
| DUR 품목 분류 목록 | `dur.db`의 `dur_product_info` | 품목별 DUR 유형 참고 |
| 임베딩 벡터 | `drug.index` | 설명 문장 유사도 검색 |
| 벡터 메타데이터 | `drug_metadata.json` | 검색 결과를 품목 및 원문 필드로 역추적 |

## SQLite 테이블

### 1. dur_rules

병용금기, 특정연령대금기, 노인주의, 임부금기, 효능군중복, 용량주의, 투여기간주의, 서방정분할주의의 규칙 행을 보관한다.

- `rule_type`은 API 종류를 식별한다.
- 품목코드와 성분코드는 숫자가 아닌 TEXT로 저장해 원래 표기를 보존한다.
- 병용금기는 `item_seq`와 `mixture_item_seq`를 모두 저장한다.
- 성분 기준 비교를 위해 `ingr_code`, `mixture_ingr_code`를 보존한다.
- 동일 품목이 여러 규칙/성분/조건으로 등장할 수 있으므로 `item_seq` 단독 UNIQUE 제약을 두지 않는다.
- 판정에 자주 쓰는 공통 필드는 별도 컬럼으로 정규화하고, API 원본 필드 전체는 `raw_json`에 함께 보존한다.

### 2. dur_product_info

`getDurPrdlstInfoList03` 결과를 보관한다. `TYPE_CODE`, `TYPE_NAME`은 품목에 연결된 DUR 유형을 참고하는 정보다. 이 목록만으로 금기 조건이나 상세 판정을 대신하지 않는다.

### 3. dur_import_runs 및 dur_import_pages

API별 전체 건수, 페이지 크기, 수집 건수, 연결 성공/미연결 건수, 완료 상태를 기록한다. `dur_import_pages`에는 페이지별 완료 내역을 저장해 네트워크가 끊겨도 이미 저장한 페이지를 건너뛰고 이어받는다.

## 조회 원칙

- 단일 품목 규칙: `item_seq = ?` 조건으로 조회한다.
- 병용금기: 두 품목의 조합을 양방향으로 검사한다. 즉 A-B와 B-A를 모두 확인한다.
- 성분 기준 판정: OCR 품목을 `item_seq`로 확정한 후, 검증된 품목-성분 연결을 통해 `ingr_code`를 비교한다.
- 연령/임부/용량/기간 관련 문구를 임의의 정규식만으로 완전한 자동판정 기준으로 간주하지 않는다. 구조화된 기준이 없는 항목은 공식 문구를 근거로 '주의 정보'로 제공하고 추가 확인이 필요한 상태로 표시한다.
- 빈 `PROHBT_CONTENT`는 '주의 없음'을 뜻하지 않는다.

## 실제 앱의 DUR 비교 흐름: 신규 약 vs 기존 복용약

실제 사용자 흐름의 주 비교 대상은 같은 처방전 안의 약끼리가 아니라, **새로 촬영/입력한 약과 사용자가 이미 복용 중으로 등록해 둔 약**이다.

### 기존 복용약 데이터 위치

현재 Android 코드의 `AlarmSettingActivity.kt`는 복약 일정을 Firestore `medicationsSchedules` 컬렉션에 저장한다. 저장하는 주요 필드는 다음과 같다.

- `userId`: Firebase 로그인 사용자의 UID
- `type`: 복약 일정은 `medicine`
- `medicineCode`: DUR 조회에 쓸 ITEM_SEQ
- `title`: 약 이름
- `startDate`, `endDate`: 복용 시작일과 종료일
- `dosage`, `frequency`, `days`, `doseTimes`: 복용 정보

복용 상태 필드나 `SCHEDULED` / `ACTIVE` / `COMPLETED` 상태 표시 기능은 만들지 않는다. 별도 약 목록을 중복 생성하지 않고 이 컬렉션의 `type == medicine` 문서를 기존 복용 일정의 원천으로 사용한다.

### DUR 복용 기간 비교 기준

DUR 조합 비교는 오늘 날짜나 약의 상태값을 사용하지 않고, **새 약과 기존 약의 저장된 복용 기간이 서로 겹치는지**만 확인한다. 과거 기록 전체를 무조건 비교하지 않고, 새 약의 복용 기간과 겹치는 기존 약 일정만 조합 비교 대상으로 사용한다.

신규 약의 기간이 `[newStart, newEnd]`, 기존 약의 기간이 `[currentStart, currentEnd]`이면 시작일과 종료일을 모두 포함해 아래 조건으로 중첩을 판단한다.

```text
currentStart <= newEnd AND currentEnd >= newStart
```

- 새 약 각각과 기존 약 각각의 기간을 비교한다. 동일한 품목코드로 여러 일정 문서가 있으면 각 문서의 기간을 따로 보존해 검사한다.
- 하루라도 기간이 겹치면 DUR 조합 조회 대상에 포함한다. 기간이 전혀 겹치지 않는 과거 기록은 조합 비교에서 제외한다.
- 날짜가 누락되었거나 형식이 잘못된 경우에는 중첩되지 않았다고 단정해 제외하지 않는다. 누락 방지를 위해 조합 조회에 포함하고 날짜 확인 경고를 표시한다.
- 기간이 겹치지 않는다는 사실만으로 안전하다고 판단하지 않는다. 약물별 반감기·잔류 효과·휴약기간은 다르므로 모든 약에 공통으로 적용할 여유기간을 임의로 추가하지 않는다.

Android는 로그인 UID로 `medicationsSchedules`를 조회하고, 본인 UID 및 `type == medicine`인 문서의 DUR 비교 필드만 Flask에 전달한다. 기간 중첩 필터는 Flask의 `DurChecker`에서 적용한다. 대량 일정에 대한 Firestore 후보 조회 최적화는 추후 필요할 때 검토한다.

### 검사 범위

1. 새로 인식·입력한 약 각각에 대해 개별 DUR 규칙(임부금기, 연령금기, 노인주의 등)을 조회한다.
2. 새 약 각각과 기간이 겹치는 기존 복용약 각각의 병용금기를 조회한다.
3. 새 처방전 내부 약끼리의 조합 검사는 보조 검사로 선택할 수 있지만, 기본 비교 흐름은 신규 약 대 기존 복용약이다.
4. 기존 복용약끼리의 조합을 새 처방 등록 때마다 다시 경고하지 않는다.
5. 같은 품목코드의 복용 기간이 겹치면 병용금기 조합으로 취급하지 않고, 동일 약의 처방 연장/중복 등록 확인 항목으로 따로 표시한다.

### 앱 연결 시점과 인증

OCR 결과와 사용자가 수정한 약품코드/복용기간을 확정한 뒤, 새 복약 일정을 Firestore에 저장하기 전에 DUR 검사를 수행한다. 검사 후 경고를 확인하고 사용자가 계속 진행하면 기존 복약 일정 등록 흐름을 이어간다.

현재 Android 프로젝트에는 Firebase Auth와 Firestore SDK가 연결되어 있다. `AlarmSettingActivity`에서 복약 일정 저장 버튼을 누르면 Android는 로그인 UID로 `medicationsSchedules`를 조회하고, 문서의 `userId`가 로그인 UID와 같으며 `type == medicine`인 기존 복약 일정에서 `medicineCode`, `title`, `startDate`, `endDate`만 골라 Flask 요청에 포함한다. 새 OCR/수정 약품은 `약품코드`, `약품명`, `복용시작일`, `복용종료일`로 전달한다. Flask는 전달받은 목록으로 로컬 SQLite를 조회하며 Firebase에 직접 접속하지 않는다. 검사 결과는 Android 다이얼로그로 표시하고 사용자가 확인한 뒤 신규 일정을 저장한다. 검사 실패 시 미검사 상태임을 명시하고 재시도/취소/검사 없이 저장 중 하나를 선택하도록 한다.

Firestore 보안 규칙은 사용자가 자신의 UID에 해당하는 문서만 읽도록 설정되어 있어야 한다. Flask의 POST /dur-check는 Firebase ID 토큰을 검증한 뒤 DUR 조회를 수행하며, 검증된 UID는 요청 컨텍스트의 g.firebase_uid에 둔다. Android는 Authorization: Bearer <Firebase ID token> 헤더를 전송한다. 누락되거나 유효하지 않은 토큰은 401, Firebase 인증 검증 기반을 사용할 수 없는 경우는 503으로 응답한다. 현재 Android에서 본인 UID의 Firestore 문서를 조회해 요청 본문을 만들지만, 이 API 자체가 서버에서 문서 소유권을 다시 조회/검증하는 구조는 아니다. 따라서 Firestore 보안 규칙의 소유권 제한이 필수이며, 향후 필요하면 검증된 g.firebase_uid를 이용해 Flask가 Firestore를 직접 조회하도록 변경할 수 있다.

### Flask DUR API

첫 번째 DUR 조회 API는 `POST /dur-check`이다.

요청 본문은 아래 두 목록으로 구성한다.

- `new_medicines`: 새 OCR/입력 약 목록. 각 항목은 약품코드(ITEM_SEQ), 약품명, 복용 시작일, 복용 종료일을 전달한다.
- `current_medicines`: 로그인 사용자의 Firestore 복약 일정 목록. 각 항목은 `medicineCode`, `title`, `startDate`, `endDate`를 전달한다.

API는 `dur_checker.py`의 기존 비교 함수를 호출해 `dur_result`를 만든다. e약은요 API는 새로 등록할 신규 약만 품목기준코드(`itemSeq`)로 정확히 조회한다. 기존 약은 DUR의 신규-기존 약품 조합 비교에만 사용하며 e약은요 자료를 별도로 조회하지 않는다. 응답에는 `dur_result`와 `easy_drug_info`가 분리되어 포함되고, e약은요 자료가 없거나 조회에 실패해도 공식 DUR 결과는 반환한다.

현재 `/dur-check`는 공식 DUR 규칙과 e약은요 설명 원문을 각각 조회한 뒤, 근거가 충분하고 `MINDLOGIC_API_KEY`가 설정된 경우 Mindlogic GPT를 통해 한국어 설명문을 생성한다. 사용자 프로필은 아직 전달하지 않으므로 AI가 나이·임신 여부·질환을 추정하지 못하도록 프롬프트에서 금지한다. 세부 원문은 `dur_result`, `easy_drug_info`로 보존하고 설명문은 `ai_explanation`에 분리한다. AI가 근거에 없는 금기·상호작용을 만들어내거나 공식 DUR 조회 결과를 임의로 뒤집지 않도록 한다.

현재 API 요청은 새 약 최대 50개, 기존 일정 최대 500개로 제한한다. e약은요는 신규 약 중 서로 다른 품목코드 최대 20개만 조회하며, 동일 프로세스에서 품목코드별 결과를 6시간 캐시한다. 기존 복용약은 e약은요 조회 대상이 아니다. 서버 환경변수 `EASY_DRUG_API_KEY`가 없으면 `easy_drug_info.status`를 `not_configured`로 반환하고 DUR 조회는 계속한다. e약은요에 일치 항목이 없으면 `not_found`, API 통신/응답 오류면 `api_error`로 구분한다. `check_easy_drug_info.py`는 실제 API 키나 네트워크 없이 코드 매칭·필드 정규화·오류 구분을 검사하고, `check_dur_api.py`는 전체 HTTP 계약을 가짜 클라이언트로 검사한다. Mindlogic 설명은 `dur_explainer.py`가 담당하며 `MINDLOGIC_API_KEY`가 없거나 근거가 부족하면 AI 호출 없이 상태를 반환한다.

## RAG와 DUR 판정의 경계

### RAG 대상

e약은요 API의 설명형 필드 중 다음을 대상으로 문서 청크를 만든다.

- `efcyQesitm`
- `useMethodQesitm`
- `atpnWarnQesitm`
- `atpnQesitm`
- `intrcQesitm`
- `seQesitm`

각 청크의 메타데이터에는 최소한 `item_seq`, `item_name`, 원본 필드명, 청크 번호를 둔다.


### AI 설명 호출과 개인정보 범위

- AI 설명은 기존 상담 요약에서 사용하는 Mindlogic Chat Completions 엔드포인트와 MINDLOGIC_API_KEY를 재사용한다. 모델은 현재 앱의 요약 코드와 동일하게 gpt-5.4를 사용한다.
- 서버는 신규 약의 품목코드와 약품명, DUR 규칙 문구(기존 약이 포함된 병용금기 조합 포함), 신규 약의 e약은요 설명 필드를 추려 AI 입력으로 만든다. 계정 UID, 사용자 이름, Firestore 문서 ID, 복약 일정의 구체적인 시작일·종료일, 건강 프로필은 AI 요청에 포함하지 않는다.
- 약품명과 약품코드는 건강 관련 정보이므로 Mindlogic 외부 API로 전달된다. 실제 서비스 적용 전 사용자 고지/동의 및 서비스 이용조건 확인이 필요하다.
- AI 설명이 생성되지 않거나 근거가 충분하지 않은 경우 원문 조회 결과를 유지하고, 실패를 안전 판정으로 바꾸지 않는다.

### 향후 사용자 프로필 기반 설명 계층

향후에는 사용자가 제공한 건강 관련 정보(예: 연령대, 임신 여부, 당뇨 등 지병)와 의약품안전나라 e약은요의 설명 자료를 함께 활용해 결과를 개인에게 이해하기 쉬운 말로 안내하는 계층을 추가할 수 있다.

- 사용자 프로필은 복약 일정과 DUR 원문 데이터와 구분된 별도 정보로 취급한다. 실제 수집 항목, 저장 범위, 동의 방식, 수정/삭제 방법은 별도 설계 후 정하며 현재 구현에는 포함하지 않는다.
- 개인화 단계는 DUR 조회 결과와 e약은요의 해당 약 공식 설명을 근거로 삼는다. 예를 들어 특정 지병이나 임신 관련 주의가 사용자 프로필과 실제로 관련 있을 때만 그 연관성을 설명한다.
- AI는 공식 문구를 쉬운 말로 재구성하고 여러 출처의 설명을 정리하는 역할로 제한한다. 근거에 없는 부작용·병용금기·환자별 위험을 만들어내거나, DUR 결과를 임의로 안전/위험 판정으로 바꾸지 않는다.
- 향후 화면은 핵심 주의 키워드와 짧은 설명 문장을 함께 쓰는 방식 등을 검토할 수 있으나, 표시 형식은 아직 결정하지 않는다.

현재 `/dur-check`의 AI 설명은 사용자 프로필을 사용하지 않는 일반 복약 정보 설명 단계다. 연령·임신·질환에 따른 개인화 설명은 사용자 동의와 프로필 항목을 별도 설계한 뒤 추가한다.

### RAG 대상이 아닌 것

DUR 금기 규칙은 벡터 유사도로 판정하지 않는다. SQLite에서 정확한 품목코드/성분코드/약품 조합을 조회하고, 판정 엔진이 결과를 만든다. LLM은 판정 결과와 공식 문구를 쉬운 말로 설명하는 용도로만 사용한다.

임베딩 모델 및 쿼리 임베딩 실행 방식(서버 내부 모델 또는 외부 임베딩 호출)은 Cloud Run 메모리/비용을 고려해 별도 검증 후 결정한다.

## 배포 및 메모리 원칙

- SQLite는 수집/검증 단계에서 오프라인으로 만든다.
- Flask 서버는 SQLite를 읽기 전용으로 열어 인덱스가 있는 조건만 조회한다.
- 요청마다 전체 DUR 데이터를 Python 객체로 로드하지 않는다.
- 실행 중 SQLite 파일을 갱신하지 않는다. 데이터 갱신은 새 파일 생성 후 서버 재배포로 반영한다.
- SQLite 파일의 실제 크기와 FAISS 인덱스/임베딩 모델의 메모리 사용량은 전체 수집 및 인덱스 생성 후 측정한다.

## 수집 스크립트

`import_dur_to_sqlite.py`는 API 9종을 순차적으로 페이지 단위 수집한다. 각 페이지의 원본 값을 `raw_json`에 보존하고 기존 `drug_data.json`에 연결되지 않는 행도 삭제하지 않는다. 페이지마다 트랜잭션을 커밋하며, `dur_building.db`에 중간 결과를 보관한다. 네트워크가 끊기면 완료된 페이지는 건너뛰고 이어받는다. 9개 API 모두 완료되고 SQLite 무결성 검사를 통과한 뒤에만 최종 `dur.db`로 이동한다. 기존 `dur.db`가 있으면 `--replace`를 명시해야 교체한다.

## 원본 백업 및 압축형 DB 생성

- `export_dur_original.py`는 `dur.db`에서 두 원본 테이블의 `raw_json`을 추출해 프로젝트 외부의 `dur_original.jsonl.gz`로 압축 보관한다. 압축 파일을 다시 열어 전체 건수와 DUR 유형별 건수를 검증한다.
- 원본 DB는 읽기 전용으로 열며, 백업 완료 전후에 수정하거나 삭제하지 않는다.
- `compact_dur_db.py`는 기존 DB의 `raw_json` 컬럼만 제외한 별도 `dur_compact.db`를 만든다. 나머지 컬럼과 수집 이력 테이블은 보존한다.
- 새 DB는 모든 보존 컬럼의 행별 값을 원본과 비교하고 `PRAGMA integrity_check`를 통과한 뒤에만 최종 파일명으로 확정한다. 기존 `dur.db`는 계속 보존한다.
- 생성된 `dur_compact.db`와 중간 파일은 `.gitignore`에서 제외한다.


## SQLite 조회 모듈

- `dur_repository.py`는 `DUR_DB_PATH` 환경변수로 지정된 SQLite를 읽기 전용(`mode=ro&immutable=1`)으로 연다.
- `immutable=1`은 데이터 파일이 실행 중 바뀌지 않는다는 전제에서만 사용한다. 배포된 DB는 버전별 파일로 교체하고, 실행 중 같은 파일을 덮어쓰지 않는다.
- SQLite의 페이지 캐시는 연결별 8MiB로 제한하고 memory-mapped I/O를 비활성화한다. 품목코드와 병용 상대 품목코드 인덱스로 필요한 행만 조회한다.
- `get_rules_for_items()`는 입력한 품목코드에 연결된 규칙을, `get_combination_prohibitions()`는 두 품목 조합을 양방향으로 검색한다. 두 함수 모두 반환 행 수에 상한을 둔다.
- `check_dur_repository.py`는 로컬에서 조회, 병용 조합, 수집 이력, 쿼리 계획을 점검한다.

## Cloud Run 데이터 파일 전달 방안

- 현재 `cloudbuild.yaml`의 Cloud Run 배포 리전은 `asia-southeast1`이다. Cloud Storage 버킷도 실제 서비스 리전과 맞춰 만든다.
- `Server/.dockerignore`는 원본 `dur.db`, 빌드 중간 DB와 압축 원본 백업을 Docker 빌드 컨텍스트에서 제외한다. 런타임용 `ocr/dur_compact.db`는 GCS에서 빌드 컨텍스트로 가져온 뒤 이미지에 포함할 수 있도록 제외하지 않는다.
- Cloud Storage FUSE 마운트는 SQLite 조회 경로로 직접 사용하지 않는다. FUSE는 POSIX 파일시스템/파일 잠금을 완전히 제공하지 않으며, Google 문서도 데이터베이스 백엔드로 쓰지 말라고 안내한다.
- 권장 경로는 Cloud Storage 버킷을 읽기 전용으로 마운트해 원본 객체를 순차 복사하고, Cloud Run ephemeral disk(전용 ext4 디스크)에 저장한 뒤 그 로컬 파일을 SQLite로 여는 것이다.
- `prepare_dur_db.py`는 `DUR_DB_SOURCE_PATH`의 파일을 8MiB 블록 단위로 `DUR_DB_PATH`에 복사하고, 크기와 SQLite 스키마 버전을 확인한다. 전체 DB를 Python 메모리에 적재하지 않는다.
- Cloud Run ephemeral disk는 인스턴스별 임시 저장소이므로 인스턴스가 종료되면 삭제된다. 새 인스턴스 시작 때 DB 객체를 다시 복사해야 한다. 데이터 파일은 Cloud Storage에 계속 보관한다.
- 실제 버킷 생성, IAM 권한 부여, ephemeral disk/volume mount 설정, 시작 명령 변경은 bucket 이름과 배포 환경을 확인한 다음 수행한다. 지금은 Cloud Run 서비스 설정이나 배포를 변경하지 않는다.

## 비용 메모 (2026-11 기준)

- Cloud Storage Standard 저장 요금은 지역별로 다르다. 공식 가격표의 regional Standard 기준 단가를 단순 적용하면 0.73GiB 저장은 한 달 약 1~2센트 수준의 저장료다. 요청/작업 비용은 별도다.
- Cloud Storage Always Free의 5GiB Standard 저장 한도는 `us-west1`, `us-central1`, `us-east1` 지역에만 적용되며, `asia-southeast1`은 포함되지 않는다.
- Cloud Run과 Cloud Storage가 같은 지역이면 Google Cloud 리소스 간 같은 지역 데이터 전송은 무료로 안내되어 있다.
- Cloud Run ephemeral disk는 할당 크기와 인스턴스 사용 시간에 따라 별도 과금될 수 있으며 Always Free 저장 한도와 다르다. 실제 사용 계정의 신규 $300 크레딧 잔액/적용 가능 여부는 Billing 화면에서 확인해야 한다.

## Cloud Storage 보관 + Docker 이미지 포함 방식 (최종 권장안)

- 실제 런타임 파일은 `dur_compact.db`이며, `dur.db` 원본과 `dur_original.jsonl.gz`는 로컬 백업으로 유지한다.
- `dur_compact.db`는 GitHub가 아닌 Cloud Storage 버킷에 별도 업로드한다.
- **구현 완료(설정 반영):** `cloudbuild.yaml`의 첫 단계에서 `gs://capstone-2026-dur-data-1/dur_compact.db`를 `Server/ocr/dur_compact.db`로 복사하고, `test -s`로 파일이 비어 있지 않은지 확인한다. 다운로드나 파일 확인이 실패하면 이후 Docker 빌드와 배포 단계는 진행되지 않는다.
- Docker 빌드는 `Server/.dockerignore`가 원본 `dur.db`, 중간 파일, 백업 파일은 제외하고 `dur_compact.db`는 포함하도록 구성한다.
- Docker 이미지가 Artifact Registry에 저장되고 Cloud Run은 이미지 내부의 SQLite 파일을 읽는다. 런타임에 Cloud Storage FUSE를 SQLite 파일시스템으로 사용하거나 인스턴스 시작 때 별도 다운로드하지 않는다.
- Cloud Build 실행 서비스 계정 `755411412293-compute@developer.gserviceaccount.com`에는 해당 버킷 범위로 `roles/storage.objectViewer` 권한을 부여했다.
- 현재 버킷 이름 `capstone-2026-dur-data-1`은 `cloudbuild.yaml`에 명시되어 있다.
- DB 데이터 갱신 시 새 버전 객체를 올리고 새 이미지 빌드를 수행한다. 실행 중인 인스턴스의 SQLite 파일은 수정하지 않는다.
- Cloud Run 컨테이너 이미지 스트리밍은 이미지 크기가 컨테이너 메모리 한도에 포함되지 않고 이미지 크기가 시작/요청 처리 시간에 직접 영향을 주지 않는다고 안내한다. 다만 실제 cold-start 및 임의 SQLite 읽기 성능은 배포 후 측정한다.

## 이전 임시 디스크 방식

- `prepare_dur_db.py`의 Cloud Storage 마운트에서 임시 디스크로 복사하는 방식은 이번 이미지 포함 방식을 선택하면서 사용하지 않는다.

## 구현 상태 및 남은 항목

- DUR 원본 9종 전체 수집, 원본 백업, 압축 DB 생성 및 로컬 조회는 완료했다.
- `dur_repository.py`와 `dur_checker.py`에서 읽기 전용 DUR 규칙 조회 및 신규 약과 기존 복용약 비교 로직을 구현했다.
- `check_dur_repository.py` 및 `check_dur_checker.py`는 로컬 DB를 대상으로 하는 수동 테스트 스크립트다.
- `POST /dur-check`는 Firebase ID 토큰 인증 후 공식 DUR 규칙을 조회하고, e약은요 API에서는 신규 약의 자료만 `itemSeq` 완전 일치 방식으로 추가 조회한다. 기존 약은 DUR 신규-기존 조합 비교에만 참여하며 e약은요 자료를 별도로 조회하지 않는다. 두 출처는 각각 `dur_result`, `easy_drug_info`에 보존한다. `MINDLOGIC_API_KEY`가 설정되어 있고 근거가 충분하면 `dur_explainer.py`가 Mindlogic GPT 설명문을 `ai_explanation`으로 생성한다. 키가 없거나 근거가 부족하면 AI 호출 없이 상태를 반환한다.
- Flask `/dur-check`의 Firebase ID 토큰 검증, Android의 Bearer 토큰 발급/Retrofit 연결, `AlarmSettingActivity`의 본인 복용 일정 조회 → DUR/e약은요 조회 → AI 설명 우선 표시 → 확인 후 저장 흐름을 구현했다. `EASY_DRUG_API_KEY`의 Cloud Run 설정, `MINDLOGIC_API_KEY`를 통한 실제 AI 생성, 실제 Android 단말 통합 테스트, Firestore 보안 규칙 확인은 별도로 검증해야 한다. 사용자 건강정보 수집/활용과 프로필 기반 개인화 설명은 아직 구현하지 않았다.
- `cloudbuild.yaml`에 Cloud Storage에서 `dur_compact.db`를 내려받는 단계를 추가했다. 다만 실제 Cloud Build 실행 및 Cloud Run 배포는 아직 확인하지 않았다. 따라서 현재 운영 중인 Cloud Run에 DUR DB가 포함되었다고 간주하지 않으며, 실제 빌드·배포 후 `/dur-check`를 호출해 검증해야 한다.
- 환자 조건에 따른 정밀 판정, FAISS 생성/연동도 아직 수행하지 않았다.
- 샘플 테스트 성공만으로 모든 DUR 규칙의 자동판정 가능성이나 임상적 안전성을 단정하지 않는다.