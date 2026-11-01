import requests
import json
import time
import math
import os
from pathlib import Path

URL = (
    "https://apis.data.go.kr/1471000/"
    "DrugPrdtPrmsnInfoService08/getDrugPrdtPrmsnInq08"
)

KEY = os.getenv("DRUG_DATA_API")

if not KEY:
    raise RuntimeError(
        "DRUG_DATA_API 환경변수가 설정되지 않았습니다."
    )
ROWS = 200

OUTPUT_PATH = Path("drug_data.json")
TEMP_PATH = OUTPUT_PATH.with_suffix(".json.tmp")

session = requests.Session()


def fetch(page):
    """API에서 한 페이지를 가져온다."""

    for attempt in range(3):
        try:
            response = session.get(
                URL,
                params={
                    "serviceKey": KEY,
                    "pageNo": page,
                    "numOfRows": ROWS,
                    "type": "json",
                },
                timeout=(5, 30),
            )

            response.raise_for_status()

            try:
                data = response.json()
            except ValueError as e:
                raise RuntimeError(
                    f"JSON 응답을 해석할 수 없습니다: {e}"
                ) from e

            # 응답 구조 대응
            root = data.get("response", data)
            header = root.get(
                "header",
                data.get("header", {})
            )

            code = str(header.get("resultCode", "00"))
            message = header.get("resultMsg", "")

            if code not in ("00", "0"):
                # 일시적인 오류만 재시도
                if code in ("05", "23"):
                    raise requests.RequestException(
                        f"API 일시 오류 {code}: {message}"
                    )

                raise RuntimeError(
                    f"API 오류 {code}: {message}"
                )

            body = root.get("body")

            if not isinstance(body, dict):
                raise RuntimeError(
                    f"예상하지 못한 응답 구조: "
                    f"{str(data)[:500]}"
                )

            return body

        except RuntimeError:
            # API의 명시적인 오류 등은 즉시 중단
            raise

        except (requests.RequestException, ValueError) as e:
            if attempt == 2:
                raise RuntimeError(
                    f"{page}페이지 요청 실패: {e}"
                ) from e

            wait = 2 ** attempt

            print(
                f"오류: {e} / {wait}초 후 재시도",
                flush=True,
            )

            time.sleep(wait)

    raise RuntimeError(
        f"{page}페이지 요청을 완료하지 못했습니다."
    )


def extract_items(body):
    """items가 목록 또는 단일 객체인 경우 모두 처리한다."""

    items = body.get("items") or []

    if isinstance(items, dict):
        items = items.get("item", [])

    if isinstance(items, dict):
        items = [items]

    if not isinstance(items, list):
        raise RuntimeError(
            f"예상하지 못한 items 구조: "
            f"{str(items)[:300]}"
        )

    return items


# --------------------------------------------------
# 1. 첫 페이지 확인
# --------------------------------------------------

print("첫 페이지 요청 중...", flush=True)

first = fetch(1)

total = int(first.get("totalCount", 0))

if total <= 0:
    raise RuntimeError(
        f"전체 품목 수가 올바르지 않습니다: {first}"
    )

first_items = extract_items(first)

print("전체 API 품목 수:", total)
print("첫 페이지 항목 수:", len(first_items))

if not first_items:
    raise RuntimeError(
        "첫 페이지에 품목이 없습니다."
    )

print(
    "첫 항목 필드:",
    list(first_items[0].keys()),
)

# 실제 API 응답에서 확인된 페이지 크기를 사용
actual_rows = int(first.get("numOfRows") or ROWS)

if actual_rows <= 0:
    raise RuntimeError(
        f"잘못된 numOfRows: {actual_rows}"
    )

pages = math.ceil(total / actual_rows)


# --------------------------------------------------
# 2. 모든 페이지 수집
# --------------------------------------------------

# ITEM_SEQ를 기준으로 중복 제거
medicines = {}

fetched_count = 0

try:
    for page in range(1, pages + 1):

        print(
            f"\n[{page}/{pages}] 페이지 요청 중...",
            flush=True,
        )

        body = first if page == 1 else fetch(page)
        items = extract_items(body)

        if not items:
            raise RuntimeError(
                f"{page}페이지 결과가 비어 있습니다."
            )

        fetched_count += len(items)
        added = 0

        for item in items:

            if not isinstance(item, dict):
                continue

            seq = item.get("ITEM_SEQ")
            name = item.get("ITEM_NAME")

            # 필수 필드 검증
            if seq is None or name is None:
                continue

            seq = str(seq).strip()
            name = str(name).strip()

            if not seq or not name:
                continue

            # 동일 ITEM_SEQ가 이미 존재하는 경우
            if seq in medicines:

                # 같은 식별자에 서로 다른 이름이 있다면
                # 임의로 덮어쓰지 않고 중단
                if medicines[seq]["item_name"] != name:
                    raise RuntimeError(
                        f"ITEM_SEQ 충돌: {seq}\n"
                        f"기존 이름: "
                        f"{medicines[seq]['item_name']}\n"
                        f"새 이름: {name}"
                    )

                continue

            # 한 객체에 두 값을 함께 저장
            medicines[seq] = {
                "item_seq": seq,
                "item_name": name,
            }

            added += 1

        print(
            f"  응답 {len(items)}건 / "
            f"신규 의약품 {added}건 / "
            f"고유 의약품 누계 {len(medicines)}건",
            flush=True,
        )

        if page < pages:
            time.sleep(0.2)

    # --------------------------------------------------
    # 3. 전체 수집 결과 검증
    # --------------------------------------------------

    print("\n수집 결과 검증 중...", flush=True)

    if fetched_count != total:
        raise RuntimeError(
            f"API 응답 건수 불일치\n"
            f"예상 건수: {total}\n"
            f"실제 수집 건수: {fetched_count}\n"
            "불완전한 JSON 저장을 중단합니다."
        )

    if not medicines:
        raise RuntimeError(
            "유효한 의약품 데이터가 없습니다."
        )

    if len(medicines) < 1000:
        raise RuntimeError(
            f"고유 의약품 수가 비정상적으로 적습니다: "
            f"{len(medicines)}"
        )

    # 약 이름순 정렬
    result = sorted(
        medicines.values(),
        key=lambda x: (
            x["item_name"],
            x["item_seq"],
        ),
    )

    # --------------------------------------------------
    # 4. 임시 파일 저장 후 최종 파일로 교체
    # --------------------------------------------------

    with open(
        TEMP_PATH,
        "w",
        encoding="utf-8",
    ) as f:
        json.dump(
            result,
            f,
            ensure_ascii=False,
            indent=2,
        )

    # 임시 파일이 완성된 후 최종 파일로 교체
    os.replace(TEMP_PATH, OUTPUT_PATH)

    print("\n" + "=" * 50)
    print("수집 완료!")
    print("전체 API 응답 건수:", fetched_count)
    print("중복 제거 후 의약품 수:", len(result))
    print("저장 파일:", OUTPUT_PATH.resolve())
    print("=" * 50)

except Exception:
    # 실패한 임시 파일만 정리
    if TEMP_PATH.exists():
        TEMP_PATH.unlink()

    raise

finally:
    session.close()