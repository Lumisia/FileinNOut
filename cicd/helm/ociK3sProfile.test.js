import assert from 'node:assert/strict'
import { existsSync, readFileSync } from 'node:fs'
import { dirname, resolve } from 'node:path'
import { fileURLToPath } from 'node:url'
import { test } from 'node:test'

const __dirname = dirname(fileURLToPath(import.meta.url))
const repoRoot = resolve(__dirname, '..', '..')

const readRepoFile = (relativePath) => readFileSync(resolve(repoRoot, relativePath), 'utf8')

test('Jenkins pipeline deploys main with immutable commit SHA image tags', () => {
  const jenkinsfilePath = resolve(repoRoot, 'Jenkinsfile')
  assert.equal(existsSync(jenkinsfilePath), true, 'root Jenkinsfile should exist')

  const jenkinsfile = readFileSync(jenkinsfilePath, 'utf8')
  assert.match(jenkinsfile, /githubPush\(\)/)
  assert.match(jenkinsfile, /IMAGE_TAG\s*=\s*(env\.)?GIT_COMMIT\.take\(12\)/)
  assert.match(jenkinsfile, /COMPOSE_IMAGE_TAG=\$\{IMAGE_TAG\}\s+docker compose .*build backend-app websocket-server frontend/)
  assert.match(jenkinsfile, /COMPOSE_IMAGE_TAG=\$\{IMAGE_TAG\}\s+docker compose .*push backend-app websocket-server frontend/)
  assert.match(jenkinsfile, /helm upgrade --install/)
  assert.match(jenkinsfile, /--set-string backend\.image\.tag="\$\{IMAGE_TAG\}"/)
  assert.match(jenkinsfile, /--set-string frontend\.image\.tag="\$\{IMAGE_TAG\}"/)
  assert.match(jenkinsfile, /--set-string websocket\.image\.tag="\$\{IMAGE_TAG\}"/)
  assert.doesNotMatch(jenkinsfile, /--set-string .*image\.tag="latest"/)
})

test('GitHub Actions deployment is manual-only because Jenkins owns main pushes', () => {
  const workflow = readRepoFile('.github/workflows/main.yml')

  assert.match(workflow, /workflow_dispatch:/)
  assert.doesNotMatch(workflow, /push:\s*\r?\n\s*branches:\s*\["main"\]/)
})

test('GitHub Actions builds multi-arch images so they run on aarch64 OCI nodes', () => {
  const workflow = readRepoFile('.github/workflows/main.yml')

  // amd64 runner + plain build = amd64-only images that fail to pull on arm64 nodes.
  // buildx must produce a linux/amd64 + linux/arm64 manifest.
  assert.match(workflow, /docker\/setup-qemu-action/)
  assert.match(workflow, /docker\/setup-buildx-action/)
  assert.match(workflow, /buildx bake/)
  assert.match(workflow, /platform=linux\/amd64,linux\/arm64/)
})

test('OCI k3s values profile uses single-node friendly resources and domains', () => {
  const valuesPath = resolve(repoRoot, 'cicd/helm/values-oci-k3s.yaml')
  assert.equal(existsSync(valuesPath), true, 'OCI k3s values overlay should exist')

  const values = readFileSync(valuesPath, 'utf8')
  assert.match(values, /workerOnly:\s*false/)
  assert.match(values, /storageClassName:\s*local-path/)
  assert.match(values, /backend:[\s\S]*replicaCount:\s*1/)
  assert.match(values, /frontend:[\s\S]*replicaCount:\s*1/)
  assert.match(values, /websocket:[\s\S]*replicaCount:\s*1/)
  assert.match(values, /redis:[\s\S]*sentinel:[\s\S]*enabled:\s*false/)
  assert.match(values, /rollout:[\s\S]*enabled:\s*false/)
  assert.match(values, /hosts:[\s\S]*frontend:[\s\S]*api:[\s\S]*swagger:/)
})

test('OCI k3s turns the old MinIO off after the R2 switch, keeping the template for re-enabling', () => {
  const baseValues = readRepoFile('cicd/helm/values.yaml')
  const ociValues = readRepoFile('cicd/helm/values-oci-k3s.yaml')
  const minioTemplatePath = resolve(repoRoot, 'cicd/helm/templates/minio-statefulset.yaml')

  // OCI 운영은 2026-12-01부터 R2를 쓰고, 옛 MinIO는 S7(2026-12-02)에서 끈다.
  assert.match(ociValues, /^minio:\s*\n(?:[ \t]+#[^\n]*\n)*[ \t]+enabled:\s*false\b/m)
  // 다시 켤 때 저장 공간 설정을 새로 쓰지 않도록 OCI용 값은 남겨 둔다.
  assert.match(ociValues, /minio:[\s\S]*storageClassName:\s*local-path/)
  assert.match(ociValues, /minio:[\s\S]*size:\s*4Gi/)

  // 기본값(로컬 등 다른 환경)과 템플릿은 그대로 둔다.
  assert.match(baseValues, /minio:[\s\S]*enabled:\s*true/)
  assert.match(baseValues, /service:[\s\S]*name:\s*minio[\s\S]*apiPort:\s*9000/)
  assert.equal(existsSync(minioTemplatePath), true, 'MinIO StatefulSet template should exist')

  const source = readFileSync(minioTemplatePath, 'utf8')
  assert.match(source, /kind:\s*Service/)
  assert.match(source, /kind:\s*StatefulSet/)
  assert.match(source, /name:\s*MINIO_ROOT_USER/)
  assert.match(source, /name:\s*MINIO_ROOT_PASSWORD/)
  assert.match(source, /server[\s\S]*\/data[\s\S]*--console-address/)
  assert.match(source, /httpGet:[\s\S]*\/minio\/health\/ready/)
  assert.match(source, /minio-data/)
  assert.match(source, /wafflebear\.workerScheduling/)
})

test('OCI k3s no longer publishes the old MinIO host, but keeps the MinIO fallback settings', () => {
  const baseValues = readRepoFile('cicd/helm/values.yaml')
  const ociValues = readRepoFile('cicd/helm/values-oci-k3s.yaml')
  const minioIngress = readRepoFile('cicd/helm/templates/minio-ingress.yaml')

  // S7: 공개 주소 minio.fileinnout.com은 더 이상 Ingress에 등록하지 않는다.
  assert.doesNotMatch(ociValues, /^\s+minio:\s*"minio\.fileinnout\.com"/m)
  // MinIO 대체 값(STORAGE_PROVIDER=minio일 때만 쓰임)은 앱 설정이 기본값 없이 읽으므로
  // 코드에서 정리하기 전까지 남긴다.
  assert.match(baseValues, /MINIO_PUBLIC_API:/)
  assert.match(ociValues, /MINIO_API:\s*"http:\/\/minio:9000"/)
  assert.match(ociValues, /MINIO_PUBLIC_API:\s*"https:\/\/minio\.fileinnout\.com"/)

  // MinIO를 켜는 환경에서는 Ingress가 minio.enabled와 호스트가 모두 있을 때만 만들어진다.
  assert.match(minioIngress, /if and \.Values\.minio\.enabled \.Values\.ingress\.enabled \.Values\.ingress\.hosts\.minio/)
  assert.match(minioIngress, /kind:\s*Ingress/)
  assert.match(minioIngress, /host:\s*\{\{ \.Values\.ingress\.hosts\.minio \| quote \}\}/)
  assert.match(minioIngress, /name:\s*\{\{ \.Values\.minio\.service\.name \}\}/)
  assert.match(minioIngress, /number:\s*\{\{ \.Values\.minio\.service\.apiPort \}\}/)
  assert.match(minioIngress, /nginx\.ingress\.kubernetes\.io\/enable-cors:\s*"true"/)
  assert.match(minioIngress, /nginx\.ingress\.kubernetes\.io\/cors-allow-methods:\s*"GET, PUT, HEAD, OPTIONS"/)
})

test('OCI k3s stores files in an S3-compatible bucket using provider-neutral env names', () => {
  const baseValues = readRepoFile('cicd/helm/values.yaml')
  const ociValues = readRepoFile('cicd/helm/values-oci-k3s.yaml')
  const appYml = readRepoFile('backend/src/main/resources/application.yml')

  assert.match(ociValues, /STORAGE_PROVIDER:\s*"s3"/)
  assert.match(ociValues, /STORAGE_CLOUD_BUCKET:\s*"fileinnout-cloud"/)
  assert.match(ociValues, /STORAGE_WORKSPACE_BUCKET:\s*"fileinnout-workspace"/)
  assert.match(ociValues, /STORAGE_REGION:\s*"auto"/)
  // The R2 endpoint contains the account ID, so it belongs in the private values only.
  assert.doesNotMatch(ociValues, /r2\.cloudflarestorage\.com/)
  assert.doesNotMatch(ociValues, /STORAGE_ENDPOINT:/)

  // Neutral names in the chart; the old AWS-specific names are gone from the chart.
  assert.doesNotMatch(baseValues, /S3AMAZON_/)
  for (const key of ['STORAGE_ENDPOINT', 'STORAGE_ACCESS_KEY', 'STORAGE_SECRET_KEY', 'STORAGE_CLOUD_BUCKET', 'STORAGE_WORKSPACE_BUCKET', 'STORAGE_REGION']) {
    assert.match(baseValues, new RegExp(`${key}:`))
  }

  // The app reads the neutral name first and falls back to the old one (old .env files keep working).
  for (const [prop, neutral, old] of [
    ['s3-endpoint', 'STORAGE_ENDPOINT', 'S3AMAZON_API'],
    ['s3-access-key', 'STORAGE_ACCESS_KEY', 'S3AMAZON_NAME'],
    ['s3-secret-key', 'STORAGE_SECRET_KEY', 'S3AMAZON_SECRET'],
    ['s3-bucket-cloud', 'STORAGE_CLOUD_BUCKET', 'S3AMAZON_CLOUD_BUCKET'],
    ['s3-bucket-work', 'STORAGE_WORKSPACE_BUCKET', 'S3AMAZON_WORKSPACE_BUCKET'],
    ['s3-region', 'STORAGE_REGION', 'S3AMAZON_REGION'],
  ]) {
    assert.match(appYml, new RegExp(`${prop}: \\$\\{${neutral}:\\$\\{${old}:\\}\\}`))
  }
})

test('environment ConfigMaps render every value as a Kubernetes string', () => {
  for (const [file, valuesPath] of [
    ['cicd/helm/templates/backend-configmap.yaml', 'backend'],
    ['cicd/helm/templates/websocket-server-configmap.yaml', 'websocket'],
  ]) {
    const source = readRepoFile(file)
    assert.doesNotMatch(source, /tpl \(toYaml \.Values\.[^)]+\.env\)/)
    assert.match(source, new RegExp(`range \\$key, \\$value := \\.Values\\.${valuesPath}\\.env`))
    assert.match(source, /tpl \(toString \$value\) \$ \| quote/)
  }
})

test('backend credentials render into a Secret, not the ConfigMap', () => {
  const values = readRepoFile('cicd/helm/values.yaml')
  const configmap = readRepoFile('cicd/helm/templates/backend-configmap.yaml')
  const secret = readRepoFile('cicd/helm/templates/backend-secret.yaml')
  const deployment = readRepoFile('cicd/helm/templates/backend-deployment.yaml')

  // 자격증명 키 목록이 values에 선언되어 있어야 한다.
  assert.match(values, /secretKeys:/)
  for (const key of ['JWT_KEY', 'DB_PASS', 'MINIO_SECRET', 'MINIO_NAME', 'MAIL_PASS', 'NAVER_CLIENT_SECRET', 'ADMIN_PASSWORD', 'PORTONE_SECRET', 'STORAGE_ACCESS_KEY', 'STORAGE_SECRET_KEY']) {
    assert.match(values, new RegExp(`secretKeys:[\\s\\S]*- ${key}`))
  }

  // ConfigMap은 secretKeys를 제외하고 렌더링한다.
  assert.match(configmap, /if not \(has \$key \$secretKeys\)/)

  // Secret은 secretKeys만 렌더링한다(Opaque + stringData).
  assert.match(secret, /kind:\s*Secret/)
  assert.match(secret, /type:\s*Opaque/)
  assert.match(secret, /stringData:/)
  assert.match(secret, /if has \$key \$secretKeys/)
  assert.match(secret, /backend-secret/)

  // 배포는 ConfigMap과 Secret을 모두 주입하고, Secret 변경 시 롤링되도록 checksum을 건다.
  assert.match(deployment, /secretRef:[\s\S]*backend-secret/)
  assert.match(deployment, /checksum\/backend-secret:/)
})

test('MariaDB and MinIO read their shared credentials from the Secret, not the ConfigMap', () => {
  const mariadb = readRepoFile('cicd/helm/templates/mariadb-statefulset.yaml')
  const minio = readRepoFile('cicd/helm/templates/minio-statefulset.yaml')
  const bootstrap = readRepoFile('cicd/helm/templates/mariadb-bootstrap-job.yaml')

  // DB_ID/DB_PASS는 backend-env에서 옮겨졌으므로 모든 소비처가 Secret을 봐야 한다.
  // (그렇지 않으면 MariaDB/MinIO가 없는 ConfigMap 키를 참조해 기동 불가가 된다.)
  assert.match(mariadb, /MARIADB_USER[\s\S]*secretKeyRef:[\s\S]*backend-secret[\s\S]*key:\s*DB_ID/)
  assert.match(mariadb, /MARIADB_PASSWORD[\s\S]*secretKeyRef:[\s\S]*backend-secret[\s\S]*key:\s*DB_PASS/)
  // DB_PASS는 더 이상 configMapKeyRef 블록 안에 있으면 안 된다(인접 패턴으로 정확히 확인).
  assert.doesNotMatch(mariadb, /configMapKeyRef:\s+name:[^\n]*\s+key:\s*DB_PASS/)

  assert.match(minio, /MINIO_ROOT_USER[\s\S]*secretKeyRef:[\s\S]*backend-secret[\s\S]*key:\s*MINIO_NAME/)
  assert.match(minio, /MINIO_ROOT_PASSWORD[\s\S]*secretKeyRef:[\s\S]*backend-secret[\s\S]*key:\s*MINIO_SECRET/)
  assert.doesNotMatch(minio, /configMapKeyRef:\s+name:[^\n]*\s+key:\s*MINIO_SECRET/)

  // bootstrap Job은 DB_ID/DB_PASS로 user 비밀번호를 재설정하므로 Secret도 주입받아야 한다.
  assert.match(bootstrap, /secretRef:[\s\S]*backend-secret/)

  // Secret 회전 시 StatefulSet도 재시작되도록 checksum을 건다.
  // (없으면 backend만 롤링되고 MariaDB/MinIO는 옛 자격증명으로 남아 인증/서명 실패.)
  assert.match(mariadb, /checksum\/backend-secret:/)
  assert.match(minio, /checksum\/backend-secret:/)
})

test('backend DB_URL and the bootstrap Job point at the same fio database', () => {
  const values = readRepoFile('cicd/helm/values.yaml')
  const bootstrap = readRepoFile('cicd/helm/templates/mariadb-bootstrap-job.yaml')

  // 2026-12-03 운영 DB에서 web 데이터베이스의 테이블을 fio로 옮겼다.
  // 두 값이 어긋나면 배포 때 Job이 빈 DB를 만들고, 앱(ddl-auto=update)은
  // 그 빈 DB에 빈 테이블을 만든 채 정상처럼 뜬다.
  const dbUrl = values.match(/^\s*DB_URL:\s*'([^']+)'/m)?.[1]
  assert.equal(dbUrl, 'jdbc:mariadb://mariadb:3306/fio')
  assert.match(bootstrap, /name:\s*MARIADB_DATABASE\s*\r?\n\s*value:\s*fio\s*$/m)
  assert.match(bootstrap, /db_name="\$\{MARIADB_DATABASE:-fio\}"/)
  assert.doesNotMatch(bootstrap, /\bweb\b/)
})

test('OCI k3s turns the old-DB bootstrap hook off after the DB move, keeping it on by default', () => {
  const baseValues = readRepoFile('cicd/helm/values.yaml')
  const ociValues = readRepoFile('cicd/helm/values-oci-k3s.yaml')
  const bootstrap = readRepoFile('cicd/helm/templates/mariadb-bootstrap-job.yaml')

  // P5(2026-12-05): 운영 fio는 data 네임스페이스의 DB2로 옮겼다. 훅은 -h mariadb(이 네임스페이스의 옛 DB1)에
  // root로 붙으므로, 켜 두면 배포 때마다 DB1에 빈 fio를 다시 만든다.
  assert.match(bootstrap, /^\{\{- if \.Values\.mariadb\.bootstrap\.enabled \}\}\r?\n/)
  assert.match(bootstrap, /\r?\n\{\{- end \}\}\s*$/)
  assert.match(baseValues, /^mariadb:[\s\S]*?\n  bootstrap:\s*\r?\n(?:[ \t]+#[^\n]*\n)*[ \t]+enabled:\s*true\b/m)
  assert.match(ociValues, /^mariadb:[\s\S]*?\n  bootstrap:\s*\r?\n(?:[ \t]+#[^\n]*\n)*[ \t]+enabled:\s*false\b/m)
})

test('Helm templates can render standard Deployments without Argo Rollouts', () => {
  for (const file of [
    'cicd/helm/templates/backend-deployment.yaml',
    'cicd/helm/templates/frontend-deployment.yaml',
    'cicd/helm/templates/websocket-server-deployment.yaml',
  ]) {
    const source = readRepoFile(file)
    assert.match(source, /rolloutEnabled/)
    assert.match(source, /apiVersion:\s*\{\{ ternary "argoproj\.io\/v1alpha1" "apps\/v1"/)
    assert.match(source, /kind:\s*\{\{ ternary "Rollout" "Deployment"/)
    assert.match(source, /type:\s*RollingUpdate/)
  }
})

test('single-node scheduling can disable worker-only affinity', () => {
  const helper = readRepoFile('cicd/helm/templates/_helpers.tpl')
  assert.match(helper, /scheduling\.workerOnly/)
  assert.match(helper, /labels/)

  for (const file of [
    'cicd/helm/templates/backend-deployment.yaml',
    'cicd/helm/templates/frontend-deployment.yaml',
    'cicd/helm/templates/websocket-server-deployment.yaml',
    'cicd/helm/templates/mariadb-statefulset.yaml',
    'cicd/helm/templates/redis-deployment.yaml',
  ]) {
    const source = readRepoFile(file)
    assert.match(source, /"root"\s+\./)
    assert.match(source, /"labels"\s+\(dict/)
  }
})

test('public ingress keeps API root private and exposes Swagger under backend context path', () => {
  const unified = readRepoFile('cicd/helm/templates/unified-ingress.yaml')
  assert.match(unified, /path:\s*\/api\/swagger-ui/)
  assert.match(unified, /path:\s*\/api\/swagger-ui\.html/)
  assert.match(unified, /path:\s*\/api\/v3\/api-docs/)
  assert.doesNotMatch(unified, /host:\s*\{\{ \$swaggerHost \| quote \}\}[\s\S]*path:\s*\/\r?\n\s*pathType:\s*Prefix/)

  const apiRedirect = readRepoFile('cicd/helm/templates/api-redirect-ingress.yaml')
  assert.match(apiRedirect, /permanent-redirect:\s*https:\/\/\{\{ \$frontendHost \}\}\/login/)
  assert.match(apiRedirect, /path:\s*\/\r?\n\s*pathType:\s*Exact/)
  assert.match(apiRedirect, /path:\s*\/api\/login\r?\n\s*pathType:\s*Exact/)

  // Swagger host root has no backing controller (404), so redirect it to the UI.
  const swaggerRedirect = readRepoFile('cicd/helm/templates/swagger-redirect-ingress.yaml')
  assert.match(swaggerRedirect, /permanent-redirect:\s*https:\/\/\{\{ \$swaggerHost \}\}\/api\/swagger-ui\/index\.html/)
  assert.match(swaggerRedirect, /host:\s*\{\{ \$swaggerHost \| quote \}\}/)
  assert.match(swaggerRedirect, /path:\s*\/\r?\n\s*pathType:\s*Exact/)
})

test('app Dockerfiles use ARM64-capable base images for OCI aarch64 nodes', () => {
  // OCI Ampere A1 nodes are aarch64. eclipse-temurin alpine tags are not published
  // for arm64 ("no match for platform in manifest"), so the backend image must use a
  // multi-arch (jammy) Temurin base instead.
  const backend = readRepoFile('cicd/backend.dockerfile')
  assert.doesNotMatch(backend, /eclipse-temurin:[^\s]*-alpine/)
  assert.match(backend, /FROM eclipse-temurin:17-jdk-jammy AS builder/)
  assert.match(backend, /FROM eclipse-temurin:17-jre-jammy/)

  // node and nginx alpine images are multi-arch (they include arm64), so they are fine.
  const websocket = readRepoFile('cicd/websocket.dockerfile')
  assert.match(websocket, /FROM node:/)
  const frontend = readRepoFile('cicd/frontend.dockerfile')
  assert.match(frontend, /FROM node:/)
  assert.match(frontend, /FROM nginx:/)
})

test('backend init container waits for the DB that DB_URL points at, not a fixed old host', () => {
  const deployment = readRepoFile('cicd/helm/templates/backend-deployment.yaml')
  const init = deployment.slice(deployment.indexOf('- name: wait-for-mariadb'), deployment.indexOf('- name: wait-for-redis'))

  // DB 전환(P5) 뒤 옛 DB가 없어도 새 Pod가 새 DB만 보고 시작해야 한다
  assert.doesNotMatch(init, /nc -z mariadb 3306/)
  assert.match(init, /configMapKeyRef:\s*\r?\n\s*name: \{\{ include "wafflebear\.fullname" \. \}\}-backend-env\s*\r?\n\s*key: DB_URL/)
  assert.match(init, /until nc -z "\$host" "\$port"/)
})
