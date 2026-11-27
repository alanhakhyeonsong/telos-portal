-- 배포 시각 (계획 portal-observe-mgmt-delivery B4, 관측 2차 D8). 처음 DEPLOYED 가 된 동기화 관찰 시각이고 앱이 한 번만 채운다.
-- 롤백으로 다시 동기화돼도 바꾸지 않는다. 배포 전후 비교(관측 화면)의 기준 시각이다.
ALTER TABLE delivery_record ADD COLUMN deployed_at TIMESTAMPTZ;

-- 기존 DEPLOYED 행은 마지막 동기화 관찰 시각으로 채운다. 그 뒤 롤백으로 다시 동기화된 행은 실제 첫 배포보다 늦은 값일 수 있다
-- (V4 이전에는 첫 배포 시각을 따로 남기지 않았다). SUPERSEDED·실패 행은 배포된 적이 없어 비운다
UPDATE delivery_record SET deployed_at = sync_observed_at WHERE status = 'DEPLOYED' AND sync_observed_at IS NOT NULL;
