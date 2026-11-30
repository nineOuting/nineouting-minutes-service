-- 2026-11-29 사용자 요청: 공용 기본 양식 설명. 화면 카드에 항목 이름 대신 보인다
UPDATE templates
SET description = '넵넵에서 제공하는 기본 회의록 양식입니다.'
WHERE owner_user_id IS NULL AND workspace_id IS NULL;

-- 공용 기본 양식을 고쳐 만든 내 기본 양식(QA 64)도 설명이 비어 있으면 같은 문구 (목록에서 기본 양식 자리를 대신한다)
UPDATE templates
SET description = '넵넵에서 제공하는 기본 회의록 양식입니다.'
WHERE personal_default = TRUE AND (description IS NULL OR description = '');
