-- 배포 기록 단위를 커밋에서 빌드로 바꾼다 (계획 portal-progressive-delivery-fixes FX-D1, 2026-12-06).
-- 같은 커밋을 다시 빌드하면 이미지(digest)가 다르고 따로 배포·롤백된다. 커밋 하나를 한 행으로 두면 재빌드가 빌드·이미지 열을 덮어쓰고
-- 이미 DEPLOYED 인 행이 새 빌드의 정지·중단에서도 DEPLOYED 로 남아 롤백 대상이 어긋났다(점진 배포 화면 검증 I1·I2).
-- 빌드 번호가 없는 행(빌드를 보지 못하고 연 기록)은 커밋마다 하나만 둔다(NULLS NOT DISTINCT, PostgreSQL 15 이상. 운영 18).
-- 과거에 합쳐진 행은 그대로 둔다(마지막 빌드 번호가 남아 있다). 어느 빌드가 언제 배포됐는지 되살릴 근거가 없다
ALTER TABLE delivery_record DROP CONSTRAINT delivery_record_uk_key;
ALTER TABLE delivery_record
    ADD CONSTRAINT delivery_record_uk_key UNIQUE NULLS NOT DISTINCT (tenant, app, environment, commit_sha, build_number);
