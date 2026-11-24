// BE OpenAPI 문서(portal-app 시험이 만든 build/openapi/portal-api.json)를 openapi/ 로 복사하고 TS 타입을 만든다.
// 먼저: (telos-portal) ./gradlew :portal-app:test --tests '*OpenApiDocTest'
// Kotlin 응답 DTO 는 null 이 아닌 필드가 늘 있다. null 가능 필드는 문서에 type null 로 들어가므로 필드는 모두 필수로 본다
import { copyFileSync, existsSync, writeFileSync } from 'node:fs'
import { fileURLToPath } from 'node:url'
import openapiTS, { astToString } from 'openapi-typescript'

const source = fileURLToPath(new URL('../../portal-app/build/openapi/portal-api.json', import.meta.url))
const snapshot = fileURLToPath(new URL('../openapi/portal-api.json', import.meta.url))
const out = fileURLToPath(new URL('../src/api/schema.d.ts', import.meta.url))

if (existsSync(source)) copyFileSync(source, snapshot)
else console.warn(`BE 문서가 없어 저장된 사본으로 만든다: ${source}`)

const ast = await openapiTS(new URL(`file://${snapshot}`), { propertiesRequiredByDefault: true })
writeFileSync(out, `// 생성 파일 (npm run api:sync). 손으로 고치지 않는다\n${astToString(ast)}`)
console.warn(`타입 생성: ${out}`)
