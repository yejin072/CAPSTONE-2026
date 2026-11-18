import itertools
import json
import re
from pathlib import Path

from rapidfuzz import fuzz


# 기존 Colab 후처리 코드의 설정값
MEDICINE_MAX_X_RATIO = 0.45
DOSAGE_MIN_X_RATIO = 0.58
DOSAGE_MAX_X_RATIO = 0.75

ROW_BELOW_HEIGHT_FACTOR = 1.35
ROW_ABOVE_HEIGHT_FACTOR = 0.65
MAX_BOX_GAP_RATIO = 0.12
MIN_MEDICINE_TEXT_LENGTH = 3

DRUG_MATCH_LIMIT = 3
DRUG_MATCH_MIN_SCORE = 75.0
DRUG_MATCH_ACCEPT_SCORE = 80.0


MEDICINE_ENDING_PATTERN = re.compile(
    r".+?"
    r"(?:정제|정|캡슐|캅셀|시럽|연고|크림|겔|패치|점안액|안연고|산제|과립|액제|현탁액|흡입액)"
    r"(?:"
    r"\d+(?:\.\d+)?"
    r"(?:mg|g|밀리그램|밀리그람|그램|mL|ml|밀리리터|μg|마이크로그램)?"
    r")?$",
    flags=re.IGNORECASE,
)

MEDICINE_EXCLUDE_WORDS = [
    "약제비", "계산서", "영수증", "금액", "수뇨", "합계",
    "현금", "카드", "환자", "성명", "주소", "전화",
    "사업자", "등록번호", "조제", "처방", "복약",
    "용법", "용량", "투약", "주의", "보관", "차광",
    "실온", "상온", "냉장", "전문가", "상의",
    "증상이", "성분",
]


def normalize_drug_name(text):
    text = str(text).casefold().strip()

    # OCR에서 붙은 앞뒤 불필요한 기호 제거
    text = re.sub(r"^[^가-힣a-z0-9]+", "", text)
    text = re.sub(r"[_*]+$", "", text)

    # 괄호 안 성분명은 별도 정보이므로 기본 이름 검색에서는 제외
    text = text.split("(")[0]

    return re.sub(r"[\W_]+", "", text)


def get_base_drug_name(name):
    return re.sub(
        r"\s*[\(（][^()（）]*[\)）]",
        "",
        str(name)
    ).strip()


def norm(text):
    return re.sub(r"\s+", "", str(text))


def norm_ocr(text):
    value = norm(text)
    replacements = {
        "，": ".", ",": ".", "·": ".", "∙": ".",
        "。": ".", "．": ".",
    }
    for old, new in replacements.items():
        value = value.replace(old, new)
    return value


def number_tokens(text):
    value = str(text)
    replacements = {
        "，": ".", ",": ".", "·": ".", "∙": ".",
        "。": ".", "．": ".",
    }
    for old, new in replacements.items():
        value = value.replace(old, new)
    return re.findall(r"\d+(?:\.\d+)?", value)


def has_korean(text):
    return bool(re.search(r"[가-힣]", str(text)))


def box_to_xyxy(box):
    # PaddleOCR 3.x rec_boxes: [x1, y1, x2, y2]
    # 8개 좌표 형식도 지원
    if hasattr(box, "tolist"):
        box = box.tolist()

    flat = []

    def flatten(value):
        if isinstance(value, (list, tuple)):
            for item in value:
                flatten(item)
        else:
            flat.append(float(value))

    flatten(box)

    if len(flat) == 4:
        x1, y1, x2, y2 = flat
        return (
            int(round(min(x1, x2))),
            int(round(min(y1, y2))),
            int(round(max(x1, x2))),
            int(round(max(y1, y2))),
        )

    if len(flat) == 8:
        points = list(zip(flat[0::2], flat[1::2]))
        xs = [p[0] for p in points]
        ys = [p[1] for p in points]
        return (
            int(round(min(xs))),
            int(round(min(ys))),
            int(round(max(xs))),
            int(round(max(ys))),
        )

    raise ValueError(f"지원하지 않는 OCR box 형식: {box!r}")


def valid_dosage_values(tokens):
    if len(tokens) != 3:
        return False

    try:
        dose = float(tokens[0])
        frequency = float(tokens[1])
        days = float(tokens[2])
    except (TypeError, ValueError):
        return False

    if not 0.01 <= dose <= 20.0:
        return False
    if not 1 <= frequency <= 8:
        return False
    if not 1 <= days <= 365:
        return False
    if not frequency.is_integer() or not days.is_integer():
        return False

    return True


def parse_numeric_dosage(text):
    tokens = number_tokens(text)
    if len(tokens) != 3 or not valid_dosage_values(tokens):
        return None

    return {
        "투약량": tokens[0],
        "제형": "",
        "횟수": tokens[1],
        "일수": tokens[2],
    }



def parse_old_dosage(text):

    text = norm_ocr(text)

    if not text:
        return None

    # 1. 투약량 및 제형
    dose_match = re.search(
        r"(\d+(?:\.\d+)?)\s*(정제|정|캡슐|캅셀)",
        text
    )

    dosage = dose_match.group(1) if dose_match else None
    form = dose_match.group(2) if dose_match else None

    # 2. 복용 횟수
    frequency_match = re.search(
        r"(\d+)\s*회",
        text
    )

    frequency = (
        frequency_match.group(1)
        if frequency_match else None
    )

    # 3. 복용 일수

    day_matches = list(
        re.finditer(r"(\d+)\s*일\s*(분)?", text)
    )

    days = None

    for match in reversed(day_matches):
        day_value = match.group(1)
        has_bun = match.group(2) is not None
        remaining = text[match.end():]

        # '1일 3회'는 하루 복용 횟수 표현으로 판단
        # 단, '1일분'처럼 분이 명시되면 일수로 인정
        if (
            not has_bun
            and day_value == "1"
            and re.match(r"\s*\d+\s*회", remaining)
        ):
            continue

        days = day_value
        break


    # 추출된 항목이 하나도 없으면 실패
    if not any([dosage, frequency, days]):
        return None

    return {
        "투약량": dosage,
        "제형": form,
        "횟수": frequency,
        "일수": days
    }


def parse_dosage(text):
    parsed = parse_numeric_dosage(text)
    if parsed is not None:
        return parsed
    return parse_old_dosage(text)


class MedicinePostProcessor:
    """Colab 후처리 로직을 Flask 서버에서 재사용하기 위한 클래스."""

    def __init__(self, drug_json_path):
        self.drug_json_path = Path(drug_json_path)
        self.normalized_medicines = self._load_drug_database()

    def _load_drug_database(self):
        with open(self.drug_json_path, "r", encoding="utf-8") as f:
            drug_data = json.load(f)

        valid_medicines = []

        for record in drug_data:
            item_name = record.get("item_name", "")

            if not item_name:
                continue

            # 정식 약품명
            full_name = normalize_drug_name(item_name)

            # 괄호 안 성분명을 제거한 기본 약품명
            base_name = normalize_drug_name(
                get_base_drug_name(item_name)
            )

            valid_medicines.append(
                (record, full_name, base_name)
            )

        # __init__에서 이 반환값을 저장하므로 반드시 반환해야 함
        return valid_medicines

    def match_medicine(
        self,
        ocr_name,
        limit=DRUG_MATCH_LIMIT,
        min_score=0
    ):
        query = normalize_drug_name(ocr_name)
        matches = []

        for medicine, full_name, base_name in self.normalized_medicines:

            # 정식 이름과 기본 이름 각각 비교
            scores = []

            for target in (full_name, base_name):
                if not target:
                    continue

                ratio_score = fuzz.ratio(query, target)
                partial_score = fuzz.partial_ratio(query, target)

                score = ratio_score * 0.7 + partial_score * 0.3

                if query == target:
                    score = 100.0
                elif len(query) >= 3 and query in target:
                    score = min(95.0, score + 15.0)

                scores.append(score)

            if not scores:
                continue

            # 두 이름 중 높은 점수 사용
            best_score = max(scores)

            if best_score >= min_score:
                matches.append({
                    "item_name": medicine["item_name"],
                    "item_seq": medicine.get("item_seq", ""),
                    "score": round(best_score, 2)
                })

        matches.sort(
            key=lambda x: x["score"],
            reverse=True
        )

        return matches[:limit]

    @staticmethod
    def _make_boxes(ocr_result):
        texts = ocr_result.get("rec_texts", [])
        raw_boxes = ocr_result.get("rec_boxes", [])
        scores = ocr_result.get("rec_scores", [])

        boxes = []

        for index, (text, raw_box, score) in enumerate(
            zip(texts, raw_boxes, scores)
        ):
            try:
                text = str(text).strip()
                if not text:
                    continue

                x1, y1, x2, y2 = box_to_xyxy(raw_box)

                if x2 <= x1 or y2 <= y1:
                    continue

                boxes.append({
                    "index": index,
                    "text": text,
                    "x1": x1, "y1": y1,
                    "x2": x2, "y2": y2,
                    "cx": (x1 + x2) / 2.0,
                    "cy": (y1 + y2) / 2.0,
                    "w": x2 - x1,
                    "h": y2 - y1,
                    "score": float(score),
                })

            except (TypeError, ValueError, IndexError):
                continue

        return boxes

    @staticmethod
    def _is_medicine_candidate(box, image_width):
        text = str(box["text"]).strip()
        normalized_text = norm(text)

        if box["cx"] > image_width * MEDICINE_MAX_X_RATIO:
            return False
        if len(normalized_text) < MIN_MEDICINE_TEXT_LENGTH:
            return False
        if not has_korean(normalized_text):
            return False
        if any(
            word in normalized_text
            for word in MEDICINE_EXCLUDE_WORDS
        ):
            return False

        return bool(
            MEDICINE_ENDING_PATTERN.fullmatch(
                normalize_drug_name(text)
            )
        )

    @staticmethod
    def _get_row_band(medicine):
        upper = (
            medicine["y1"]
            - medicine["h"] * ROW_ABOVE_HEIGHT_FACTOR
        )
        lower = (
            medicine["y2"]
            + medicine["h"] * ROW_BELOW_HEIGHT_FACTOR
        )
        return upper, lower

    @classmethod
    def _is_in_same_medicine_row(cls, box, medicine):
        row_y1, row_y2 = cls._get_row_band(medicine)

        if row_y1 <= box["cy"] <= row_y2:
            return True

        overlap = (
            min(box["y2"], row_y2)
            - max(box["y1"], row_y1)
        )
        return overlap > 0

    @staticmethod
    def _is_in_dosage_column(box, medicine, image_width):
        if box["cx"] <= medicine["x2"]:
            return False

        dosage_min_x = image_width * DOSAGE_MIN_X_RATIO
        dosage_max_x = image_width * DOSAGE_MAX_X_RATIO

        if box["cx"] < dosage_min_x or box["cx"] > dosage_max_x:
            return False

        return True

    @staticmethod
    def _is_numeric_box(text):
        return bool(
            re.fullmatch(r"\d+(?:\.\d+)?", norm_ocr(text))
        )

    def _collect_dosage_candidates(
        self,
        medicine,
        boxes,
        image_width
    ):
        candidates = []

        for box in boxes:
            if not self._is_in_dosage_column(
                box, medicine, image_width
            ):
                continue

            if not self._is_in_same_medicine_row(box, medicine):
                continue

            if self._is_numeric_box(box["text"]):
                candidates.append(box)
                continue

            if parse_dosage(box["text"]) is not None:
                candidates.append(box)

        candidates.sort(
            key=lambda box: (box["x1"], box["y1"])
        )

        return candidates

    @staticmethod
    def _extract_group_tokens(group):
        ordered = sorted(group, key=lambda box: box["x1"])
        tokens = []

        for box in ordered:
            tokens.extend(number_tokens(box["text"]))

        return tokens

    @staticmethod
    def _valid_group_spacing(group, image_width):
        ordered = sorted(group, key=lambda box: box["x1"])

        for index in range(len(ordered) - 1):
            gap = (
                ordered[index + 1]["x1"]
                - ordered[index]["x2"]
            )
            gap = max(0, gap)

            if gap > image_width * MAX_BOX_GAP_RATIO:
                return False

        return True

    @classmethod
    def _dosage_group_score(cls, group, medicine):
        ordered = sorted(group, key=lambda box: box["x1"])
        row_y1, row_y2 = cls._get_row_band(medicine)
        row_center = (row_y1 + row_y2) / 2.0

        y_score = sum(
            abs(box["cy"] - row_center)
            for box in ordered
        )

        confidence_score = sum(
            box["score"] for box in ordered
        )

        gap_score = 0

        for index in range(len(ordered) - 1):
            gap = (
                ordered[index + 1]["x1"]
                - ordered[index]["x2"]
            )

            if gap > 0:
                gap_score += gap

        return float(
            y_score + gap_score * 0.05 - confidence_score * 5.0
        )


    def _collect_valid_dosage_groups(
        self,
        medicine,
        boxes,
        image_width
    ):
        valid_groups = []
        seen_group_keys = set()

        # 1. 문장형 복용법 별도 수집
        for box in boxes:
            if box["x1"] <= medicine["x2"]:
                continue

            if not self._is_in_same_medicine_row(box, medicine):
                continue

            parsed = parse_old_dosage(box["text"])

            if parsed is None:
                continue

            box_ids = (box["index"],)

            if box_ids in seen_group_keys:
                continue

            seen_group_keys.add(box_ids)

            tokens = [
                parsed["투약량"],
                parsed["횟수"],
                parsed["일수"],
            ]

            valid_groups.append({
                "group": [box],
                "box_ids": frozenset(box_ids),
                "tokens": tokens,
                "parsed": parsed,
                "score": self._dosage_group_score(
                    [box], medicine
                ),
            })

        # 2. 기존 숫자 박스 조합 방식 유지
        candidates = self._collect_dosage_candidates(
            medicine, boxes, image_width
        )

        for group_size in range(
            1,
            min(3, len(candidates)) + 1
        ):
            for group in itertools.combinations(
                candidates, group_size
            ):
                group = sorted(
                    group,
                    key=lambda box: box["x1"]
                )

                tokens = self._extract_group_tokens(group)

                if len(tokens) != 3:
                    continue

                if not valid_dosage_values(tokens):
                    continue

                if not self._valid_group_spacing(
                    group, image_width
                ):
                    continue

                box_ids = tuple(
                    sorted(box["index"] for box in group)
                )

                if box_ids in seen_group_keys:
                    continue

                seen_group_keys.add(box_ids)

                valid_groups.append({
                    "group": group,
                    "box_ids": frozenset(box_ids),
                    "tokens": tokens,
                    "parsed": {
                        "투약량": tokens[0],
                        "제형": "",
                        "횟수": tokens[1],
                        "일수": tokens[2],
                    },
                    "score": self._dosage_group_score(
                        group, medicine
                    ),
                })

        valid_groups.sort(
            key=lambda item: item["score"]
        )

        return valid_groups

    
    @staticmethod
    def _search_global_assignment(medicine_records):
        search_records = sorted(
            medicine_records,
            key=lambda record: (
                len(record["options"]),
                record["medicine"]["cy"],
            ),
        )

        best_assignment = {}
        best_match_count = -1
        best_total_score = float("inf")

        current_assignment = {}
        used_box_ids = set()
        memo = {}

        def search(position, match_count, total_score):
            nonlocal best_assignment
            nonlocal best_match_count
            nonlocal best_total_score

            remaining = len(search_records) - position

            if match_count + remaining < best_match_count:
                return

            if position >= len(search_records):
                is_better = (
                    match_count > best_match_count
                    or (
                        match_count == best_match_count
                        and total_score < best_total_score
                    )
                )

                if is_better:
                    best_match_count = match_count
                    best_total_score = total_score
                    best_assignment = current_assignment.copy()

                return

            state_key = (
                position,
                tuple(sorted(used_box_ids))
            )

            previous = memo.get(state_key)

            if previous is not None:
                previous_count, previous_score = previous

                if (
                    match_count < previous_count
                    or (
                        match_count == previous_count
                        and total_score >= previous_score
                    )
                ):
                    return

            memo[state_key] = (match_count, total_score)

            record = search_records[position]
            medicine_index = record["medicine_index"]

            for option in record["options"]:
                if used_box_ids.intersection(option["box_ids"]):
                    continue

                used_box_ids.update(option["box_ids"])
                current_assignment[medicine_index] = option

                search(
                    position + 1,
                    match_count + 1,
                    total_score + option["score"],
                )

                del current_assignment[medicine_index]
                used_box_ids.difference_update(option["box_ids"])

            # 복약정보를 배정하지 않는 경우
            search(position + 1, match_count, total_score)

        search(0, 0, 0.0)

        return best_assignment

    def process(self, ocr_result, image_width, image_height=None):
        """
        Args:
            ocr_result: PaddleOCR 3.x result[0].json["res"] 데이터
            image_width: 원본 이미지 너비
            image_height: 원본 이미지 높이(현재 로직에서는 미사용)

        Returns:
            약품명 및 복약정보 결과 리스트
        """

        boxes = self._make_boxes(ocr_result)

        medicine_candidates = []

        for box in boxes:
            if not self._is_medicine_candidate(box, image_width):
                continue

            matches = self.match_medicine(
                box["text"],
                limit=DRUG_MATCH_LIMIT,
                min_score=DRUG_MATCH_MIN_SCORE
            )

            # 의약품 DB에서 80점 이상 매칭되는 경우만 약품 후보로 인정
            if matches and matches[0]["score"] >= DRUG_MATCH_ACCEPT_SCORE:
                medicine_candidates.append(box)

        medicine_candidates.sort(key=lambda box: (box["cy"], box["x1"]))

        medicine_candidates.sort(
            key=lambda box: (box["cy"], box["x1"])
        )

        if not medicine_candidates:
            return []

        medicine_records = []

        for medicine_index, medicine in enumerate(
            medicine_candidates
        ):
            drug_matches = self.match_medicine(
                medicine["text"],
                limit=DRUG_MATCH_LIMIT,
                min_score=70,
            )

            print("\n[약품명 매칭 디버깅]")
            print("OCR 원본:", medicine["text"])

            for candidate in drug_matches:
                print(
                    f"후보: {candidate['item_name']} | "
                    f"코드: {candidate['item_seq']} | "
                    f"점수: {candidate['score']}"
                )

            dosage_options = self._collect_valid_dosage_groups(
                medicine,
                boxes,
                image_width,
            )

            medicine_records.append({
                "medicine_index": medicine_index,
                "medicine": medicine,
                "options": dosage_options,
                "drug_matches": drug_matches,
            })

        best_assignment = self._search_global_assignment(
            medicine_records
        )

        print("\n========== 전체 복용량 배정 결과 ==========")

        for record in medicine_records:
            index = record["medicine_index"]
            medicine = record["medicine"]
            found = best_assignment.get(index)

            print(f"\n약품: {medicine['text']}")
            print("복용량 선택지:", len(record["options"]))

            if found is None:
                print("배정 결과: 없음")
            else:
                print("배정 결과:", found["parsed"])



        results = []

        for record in medicine_records:
            drug_matches = record["drug_matches"]
            best_candidate = (
                drug_matches[0] if drug_matches else None
            )

            # DB 매칭이 안 됐거나 점수가 기준 미달이면 제외
            if (
                best_candidate is None
                or best_candidate["score"] < DRUG_MATCH_ACCEPT_SCORE
            ):
                continue

            # 복용량 배정에 실패해도 약품 정보는 반환
            found = best_assignment.get(
                record["medicine_index"]
            )

            parsed = found["parsed"] if found else {}

            results.append({
                "약품코드": best_candidate["item_seq"],
                "약품명": best_candidate["item_name"],
                "복용량": parsed.get("투약량"),
                "횟수": parsed.get("횟수"),
                "일수": parsed.get("일수"),
                "점수": best_candidate["score"],
            })

        return results