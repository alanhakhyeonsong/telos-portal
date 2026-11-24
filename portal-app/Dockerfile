# syntax=docker/dockerfile:1
# portal-api 이미지 (5-5 P7, design.md §3.11.5). 빌드 컨텍스트는 portal-app/ 이다(파이프라인 D3).
# RUN 이 없어 에뮬레이션 없이 여러 아키텍처(linux/amd64, linux/arm64)로 빌드되고 index digest 가 나온다.
# JAR 은 파이프라인의 테스트·패키징 단계가 만든 build/libs/app.jar 다. 비밀값·환경별 설정은 넣지 않는다(실행 때 Secret·ConfigMap)
FROM eclipse-temurin:25-jre@sha256:a640968ae55027b322cedd5f8228b01a84baff0b9e9360e47601c6a111ba1699

ARG TELOS_SOURCE_SHA=unknown
ARG TELOS_BUILD_ID=unknown
ARG TELOS_BUILD_TIME=unknown
ENV TELOS_SOURCE_SHA=${TELOS_SOURCE_SHA} \
    TELOS_BUILD_ID=${TELOS_BUILD_ID} \
    TELOS_BUILD_TIME=${TELOS_BUILD_TIME}
LABEL org.opencontainers.image.title="portal-api" \
      org.opencontainers.image.revision="${TELOS_SOURCE_SHA}" \
      org.opencontainers.image.source="https://github.com/alanhakhyeonsong/telos-portal"

WORKDIR /app
COPY --chown=10001:10001 build/libs/app.jar /app/app.jar
USER 10001:10001
EXPOSE 8080
# 루트 파일시스템은 읽기 전용이고 /tmp 만 쓸 수 있다(표준 앱 차트). JVM 임시 파일도 /tmp 로 간다
ENTRYPOINT ["java", "-XX:MaxRAMPercentage=75", "-Djava.io.tmpdir=/tmp", "-jar", "/app/app.jar"]
