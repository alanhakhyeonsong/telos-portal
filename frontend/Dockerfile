# syntax=docker/dockerfile:1
# portal-web 이미지 (5-5 P7, design.md §3.11.5): FE 빌드 결과(dist/) 정적 파일만 비루트 nginx 로 준다. 빌드 컨텍스트는 frontend/ 다(D3).
# RUN 이 없어 에뮬레이션 없이 여러 아키텍처로 빌드된다. dist/ 는 파이프라인의 패키징 단계(npm run build)가 만든다.
# 비밀값·환경별 설정을 넣지 않는다. API 는 같은 호스트의 /api 다(Gateway 경로 분기)
FROM nginxinc/nginx-unprivileged:1.30.6-alpine@sha256:f5116ed4606f3eb015dd4a8e28cb9b351476dc0ad4bc6e9f93b19cec130cdf03

ARG TELOS_SOURCE_SHA=unknown
ARG TELOS_BUILD_ID=unknown
ARG TELOS_BUILD_TIME=unknown
LABEL org.opencontainers.image.title="portal-web" \
      org.opencontainers.image.revision="${TELOS_SOURCE_SHA}" \
      org.opencontainers.image.source="https://github.com/alanhakhyeonsong/telos-portal"

COPY nginx/nginx.conf /etc/nginx/nginx.conf
COPY dist/ /usr/share/nginx/html/
USER 101:101
EXPOSE 8080
# 이미지 기본 entrypoint 는 시작 때 설정 파일을 고치려 한다(루트 파일시스템 읽기 전용과 맞지 않는다). nginx 를 바로 띄운다
ENTRYPOINT ["nginx", "-g", "daemon off;"]
