<div align="center">
<img src="./images/mainimage.png" alt="FileInNOut Main" />
</div>

<div align="center">
<h3>파일 관리, 실시간 문서 협업, 채팅을 하나로 연결한 통합 워크스페이스</h3>
<p>
<b>파일 저장소</b>, <b>실시간 문서 편집</b>, <b>협업 채팅</b>, <b>알림</b>을 하나의 서비스로 통합한 협업 플랫폼입니다.<br/>
업무 도구 간 전환 비용을 줄이고, 팀 단위 협업 흐름을 자연스럽게 이어주는 것을 목표로 합니다.
</p>
</div>

<div align="center">
<table border="0" width="80%">
<tr>
<td align="center" colspan="4">
<b>MAINTAINER</b>
</td>
</tr>
<tr>
<td align="center" width="25%">
<a href="https://github.com/Lumisia">
<img src="https://github.com/Lumisia.png" width="100"/>

최재원
</a>
</td>
</tr>
</table>

<p>
🏁 <b>한화시스템 BEYOND SW 캠프 24기 4인 팀 프로젝트</b>(2026.01 ~ 2026.04)로 시작한 서비스를<br/>
수료 후 개인 리포지토리로 이어받아 <b>단독으로 운영·고도화</b>하고 있습니다. (2026.06 ~ )<br/>
<a href="https://github.com/beyond-sw-camp/be24-3rd-ShakeShackFile-In-N-Out-File" target="_blank" rel="noopener noreferrer">원본 팀 리포지토리 ↗</a>
</p>
</div>

<div align="center">
<a href="#프로젝트-소개">소개</a> &nbsp;|&nbsp;
<a href="#서비스-도메인">라이브 데모</a> &nbsp;|&nbsp;
<a href="#담당--고도화">담당 & 고도화</a> &nbsp;|&nbsp;
<a href="#트러블슈팅">트러블슈팅</a> &nbsp;|&nbsp;
<a href="#기술-스택">기술 스택</a> &nbsp;|&nbsp;
<a href="#로컬-실행">로컬 실행</a> &nbsp;|&nbsp;
<a href="#모니터링--운영-대시보드">모니터링</a> &nbsp;|&nbsp;
<a href="#시스템-아키텍처">아키텍처</a> &nbsp;|&nbsp;
<a href="#데이터베이스-설계">ERD</a> &nbsp;|&nbsp;
<a href="#배포-서버">배포 서버</a>
</div>

<hr/>

<h2 id="프로젝트-소개">프로젝트 소개</h2>

<div align="center">
<p><b>"전환 비용(Switching Cost)을 줄이는 협업 중심 통합 환경"</b></p>
<p>
FileInNOut은 클라우드 파일 저장소, 실시간 문서 협업, 채팅, 알림 기능을 하나의 흐름으로 연결한 워크스페이스입니다.<br/>
사용자는 웹상에서 파일을 관리하고, 문서를 공동 편집하며, 팀원과 실시간으로 소통할 수 있습니다.
</p>
</div>

<h3>Problem & Solution</h3>

<table width="100%">
<tr>
<td width="50%" valign="top">
<h3>Problem (Pain Points)</h3>
<ul>
<li><b>도구의 분리</b>: 파일 저장, 문서 작성, 협업 채팅이 각각 따로 존재해 업무 흐름이 끊어지는 문제</li>
<li><b>협업의 단절</b>: 문서 작업 중인 맥락과 커뮤니케이션이 분리되어 팀 협업 속도가 느려지는 문제</li>
<li><b>복잡한 공유 구조</b>: 파일, 채팅, 워크스페이스마다 공유/초대 흐름이 달라 관리가 어려운 문제</li>
</ul>
</td>
<td width="50%" valign="top">
<h3>Solution (Key Values)</h3>
<ul>
<li><b>통합 협업 공간</b>: 파일, 문서, 채팅, 초대, 알림을 하나의 서비스 안에서 연결</li>
<li><b>실시간 협업 환경</b>: WebSocket, SSE, Yjs 기반 실시간 상호작용 지원</li>
<li><b>유연한 공유 구조</b>: 개인, 그룹, 관계 기반으로 파일/채팅/워크스페이스 공유 가능</li>
</ul>
</td>
</tr>
</table>

<hr/>

<h2 id="서비스-도메인">라이브 데모</h2>
<div align="center">
<a href="https://fileinnout.lumisia.dev/" target="_blank" rel="noopener noreferrer">
<p>fileinnout.lumisia.dev</p>
</a>
</div>

<hr/>

<h2 id="담당--고도화">담당 & 수료 후 고도화</h2>

**팀 프로젝트 시절 담당 (2026.01 ~ 2026.04) — 워크스페이스 도메인 · WebSocket 백엔드**

- 워크스페이스 CRUD·권한 검증 API 설계, 내부 에셋 저장 구조 설계
- 실시간 협업 문서 구현 — Yjs WebSocket + Editor.js, 블록 단위 CRDT 병합
- 초대·반려·알림 (SSE, STOMP WebSocket), Redis Pub/Sub 기반 다중 인스턴스 이벤트 전파
- Argo Rollouts 블루/그린 배포

**수료 후 단독 고도화 (2026.06 ~ )** — 아래 항목은 전부 수료 후 혼자 작업한 내용입니다.

- **안정성** — 프록시 경유 실운영 HTTPS 환경으로 이전하며 드러난 SSE 연결 끊김·재연결 반복을 단일 연결 통합 + heartbeat로 해결, OAuth 쿠키 도메인 이슈 해결 (서브도메인 콜백 인증 실패, Tomcat RFC6265 거부)
- **보안·운영** — DB·MinIO 자격증명 ConfigMap→Secret 분리 + 회전 시 재기동 checksum, MinIO presigned URL 외부 HTTPS 서명
- **인프라** — GitHub Actions 멀티아치(amd64+arm64) buildx 빌드, OCI ARM64 노드 k3s에 Helm 배포
- **관측** — Prometheus·Grafana·Jaeger·Kiali 구축 후 방문자 읽기 전용 공개 (하단 모니터링 섹션)
- **기능** — 워크스페이스 버전 비교·복구, 파일 스트리밍 다운로드, 공개 데모 계정 + 저장 쿼터
- **품질** — SSE heartbeat·OAuth 쿠키·스토리지 정책 회귀 테스트 작성 (`backend/src/test`)

<hr/>

<h2 id="트러블슈팅">기술적 의사결정 & 트러블슈팅</h2>

| 문제 | 접근 | 결과 |
|---|---|---|
| 동시 편집 시 마지막 저장자가 다른 사용자의 편집을 덮어씀 | 편집 잠금 / LWW / OT / CRDT 비교 후 **CRDT(Yjs)** 채택, 병합 단위를 문서 전체에서 **블록 단위 Y.Map**으로 재설계 | 동시 편집 유실 0, 변경 블록만 렌더링 |
| 워크스페이스 목록 30초 폴링 + 전체 엔티티 조회 | **SSE 푸시** 전환 + **Projection·페이지네이션** 조회 | TPS 32.7 → 192.4 (5.9배), 평균 응답 89% 감소 — nGrinder 100 VU |
| 다중 인스턴스 환경에서 SSE 알림 누락 | **Redis Pub/Sub** 이벤트 버스로 인스턴스 간 중계 | 어느 인스턴스에 연결돼도 동일 알림 수신 |

→ 상세 분석 · 전후 코드 · nGrinder 리포트: <a href="https://lumisia.github.io/projects/fileinnout/" target="_blank" rel="noopener noreferrer"><b>포트폴리오 트러블슈팅 전문</b></a>


<h2 id="기술-스택">기술 스택</h2>

<div align="center">
<h3>Backend & Storage</h3>
<img src="https://img.shields.io/badge/Java-ED8B00?style=for-the-badge&logo=openjdk&logoColor=white" alt="Java">
<img src="https://img.shields.io/badge/Spring_Boot-6DB33F?style=for-the-badge&logo=springboot&logoColor=white" alt="Spring Boot">
<img src="https://img.shields.io/badge/Spring_Security-6DB33F?style=for-the-badge&logo=springsecurity&logoColor=white" alt="Spring Security">
<img src="https://img.shields.io/badge/JWT-000000?style=for-the-badge&logo=jsonwebtokens&logoColor=white" alt="JWT">
<img src="https://img.shields.io/badge/MariaDB-003545?style=for-the-badge&logo=mariadb&logoColor=white" alt="MariaDB">
<img src="https://img.shields.io/badge/MinIO-C72E49?style=for-the-badge&logo=minio&logoColor=white" alt="MinIO">

<h3>Frontend</h3>
<img src="https://img.shields.io/badge/Vue.js-4FC08D?style=for-the-badge&logo=vuedotjs&logoColor=white" alt="Vue.js">
<img src="https://img.shields.io/badge/Vite-646CFF?style=for-the-badge&logo=vite&logoColor=white" alt="Vite">
<img src="https://img.shields.io/badge/Pinia-FFD859?style=for-the-badge&logo=pinia&logoColor=black" alt="Pinia">
<img src="https://img.shields.io/badge/Axios-5A29E4?style=for-the-badge&logo=axios&logoColor=white" alt="Axios">
<img src="https://img.shields.io/badge/Tailwind_CSS-06B6D4?style=for-the-badge&logo=tailwindcss&logoColor=white" alt="Tailwind CSS">

<h3>Realtime & Collaboration</h3>
<img src="https://img.shields.io/badge/WebSocket-010101?style=for-the-badge&logo=websocket&logoColor=white" alt="WebSocket">
<img src="https://img.shields.io/badge/STOMP-2E7D32?style=for-the-badge" alt="STOMP">
<img src="https://img.shields.io/badge/SSE-1E88E5?style=for-the-badge" alt="SSE">
<img src="https://img.shields.io/badge/Yjs-FFB300?style=for-the-badge" alt="Yjs">
<img src="https://img.shields.io/badge/Editor.js-FF6B00?style=for-the-badge" alt="Editor.js">

<h3>Infrastructure</h3>
<img src="https://img.shields.io/badge/Nginx-009639?style=for-the-badge&logo=nginx&logoColor=white" alt="Nginx">
<img src="https://img.shields.io/badge/HAProxy-1E90FF?style=for-the-badge&logo=haproxy&logoColor=white" alt="HAProxy">
<img src="https://img.shields.io/badge/Linux-FCC624?style=for-the-badge&logo=linux&logoColor=black" alt="Linux">
<img src="https://img.shields.io/badge/Docker-2496ED?style=for-the-badge&logo=docker&logoColor=white" alt="Docker">
</div>

<hr/>

<h2 id=".env-파일-설정"> .env 파일 설정 </h2>
<details>
<summary>.env 파일 설정하기</summary>
제 git 주소로 하신다면 .env 설정을 모두 하셔야지만 모든 파일들이 정상적으로 돌아갑니다.

```
# --- Server & SSL Settings ---
KEYSTORE=your_keystore_path_or_classpath
KEYSTORETYPE=your_keystore_type_ex_PKCS12
KEYSTOREPASS=your_keystore_password

# --- Database Settings (MariaDB) ---
DB_SERVER=your_db_driver_class_name
DB_URL=your_db_jdbc_url
DB_ID=your_db_username
DB_PASS=your_db_password

# --- Redis Settings ---
REDIS_HOST=your_redis_host_ip
REDIS_PORT=your_redis_port

# --- JWT Settings ---
JWT_KEY=your_jwt_secret_key_random_string
JWT_EXPIRE=your_jwt_expiration_time_ms

# --- Admin Account Settings ---
ADMIN_EMAIL=your_admin_email_address
ADMIN_NAME=your_admin_display_name
ADMIN_ROLE=your_admin_role_ex_ROLE_ADMIN
ADMIN_PASSWORD=your_admin_account_password

# --- App URL Settings ---
APP_FRONTEND_URL=your_frontend_base_url
APP_BACKEND_URL=your_backend_base_url
APP_SECURE_COOKIE=your_secure_cookie_boolean_true_or_false

# --- OAuth2 Client Settings (Google) ---
GOOGLE_CLIENT_ID=your_google_client_id
GOOGLE_CLIENT_SECRET=your_google_client_secret

# --- OAuth2 Client Settings (Naver) ---
NAVER_CLIENT_ID=your_naver_client_id
NAVER_CLIENT_SECRET=your_naver_client_secret

# --- OAuth2 Client Settings (Kakao) ---
CLIENT_ID=your_kakao_client_id
CLIENT_SECRET=your_kakao_client_secret

# --- Mail Settings (Gmail) ---
MAIL_PORT=your_smtp_mail_port
MAIL_ID=your_mail_username_or_email
MAIL_PASS=your_mail_app_password

# --- MinIO & S3 Storage Settings ---
STORAGE_PROVIDER=your_storage_provider_minio_or_s3
MINIO_API=your_minio_endpoint_url
MINIO_NAME=your_minio_access_key
MINIO_SECRET=your_minio_secret_key
MINIO_CLOUD_BUCKET=your_minio_cloud_bucket_name
MINIO_WORKSPACE_BUCKET=your_minio_workspace_bucket_name
MINIO_REGION=your_minio_region_name

# --- S3-compatible storage (R2, AWS S3, Silo ...; STORAGE_PROVIDER=s3) ---
STORAGE_ENDPOINT=your_s3_compatible_endpoint_url
STORAGE_PUBLIC_ENDPOINT=optional_public_endpoint_for_presigned_urls
STORAGE_ACCESS_KEY=your_storage_access_key
STORAGE_SECRET_KEY=your_storage_secret_key
STORAGE_CLOUD_BUCKET=your_cloud_bucket_name
STORAGE_WORKSPACE_BUCKET=your_workspace_bucket_name
STORAGE_REGION=your_region_or_auto

# --- PortOne Settings ---
PORTONE_SECRET=your_portone_api_secret
```
이 안에 있는 your_~~ 쪽들에 값들을 넣고 환경 변수에다가 .env 파일을 세팅해야 합니다.
</details>

### lumisia.dev 운영 전환

Jenkins는 OCI 기본값과 비공개 설정을 먼저 읽고 마지막으로 `cicd/helm/values-lumisia.yaml`을 적용합니다. 새 프런트 주소는 `https://fileinnout.lumisia.dev`, API 기본 주소는 `https://api.lumisia.dev/fileinnout/api`입니다. 인증 메일과 초대 링크도 이 값을 사용합니다.

- 원본 인증서를 `fileinnout` 네임스페이스의 TLS Secret `lumisia-origin-tls`에 설치합니다. 같은 API 호스트를 제공하는 Callog도 같은 인증서를 참조합니다.
- Naver Developers → 애플리케이션 → API 설정 → 네이버 로그인에서 서비스 URL에 새 프런트 주소를, Callback URL에 `https://api.lumisia.dev/fileinnout/api/login/oauth2/code/naver`를 등록합니다.
- Cloudflare R2의 `fileinnout-cloud`와 `fileinnout-workspace` → 설정 → CORS 정책에서 기존 업로드 규칙의 허용 원본에 `https://fileinnout.lumisia.dev`를 추가합니다.
- 배포 후 새 프런트에서 로그인, 파일 업로드, 초대 메일 링크를 확인합니다. OCI에서 새 호스트의 인증서를 제공하면 Cloudflare의 `lumisia.dev` 암호화 모드를 `전체(엄격)`으로 설정합니다.

<hr/>

<h2 id="로컬-실행">로컬 실행</h2>

전체 스택(프론트 + 백엔드 + WebSocket 서버 + MariaDB + Redis + MinIO)을 Docker Compose로 한 번에 기동합니다.

```bash
cp .env.example .env    # placeholder 값 채우기 (위 .env 섹션 참고)
./docker-up.sh          # Windows: ./docker-up.ps1
```

- 프론트: http://localhost · Swagger: http://localhost:8080/swagger-ui.html
- 구성 서비스·운영 명령 상세: <a href="./DOCKER.md">DOCKER.md</a>
- 백엔드 테스트 실행: `cd backend && ./gradlew test`

<hr/>


<h2 id="swagger-api-문서">Swagger API 문서</h2>
<details>
<summary>Swagger API 문서 상세 보기</summary>

<a href="https://swagger.lumisia.dev/api/swagger-ui/index.html" target="_blank"> 🚀 Swagger API 명세서 (Live)</a>
<p>백엔드 API 명세와 테스트는 Swagger UI에서 확인할 수 있습니다.</p>
</details>

<hr/>

<h2 id="시스템-아키텍처">시스템 아키텍처</h2>
<details>
<summary>시스템 아키텍처 상세 보기</summary>

<img src="./images/fileinnout.system_architecture.png" alt="FileInNOut System Architecture" width="1000"/>
</details>

<hr/>

<h2 id="데이터베이스-설계">데이터베이스 설계 (ERD)</h2>
<details>
<summary>데이터베이스 설계도(ERD) 상세 보기</summary>

<img src="/images/DB.png" alt="ERD" width="850"/>
</details>

<hr/>

<h2 id="모니터링--운영-대시보드">모니터링 & 운영 대시보드</h2>

<p>k3s 클러스터 위에서 운영 중인 옵저버빌리티 / 운영 도구 대시보드입니다. 관측 UI는 익명 read-only로 공개되어 있습니다.</p>

<div align="center">
<a href="https://grafana.fileinnout.com/d/rYdddlPWk/node-exporter-full?orgId=1&from=now-5m&to=now&timezone=browser&var-ds_prometheus=PBFA97CFB590B2093&var-job=kubernetes-service-endpoints&var-nodename=instance20260526051902&var-node=10.0.0.164:9100&refresh=1m" target="_blank" rel="noopener noreferrer"><img src="https://img.shields.io/badge/Grafana-F46800?style=for-the-badge&logo=grafana&logoColor=white" alt="Grafana"/></a>
<a href="https://prometheus.fileinnout.com/targets" target="_blank" rel="noopener noreferrer"><img src="https://img.shields.io/badge/Prometheus-E6522C?style=for-the-badge&logo=prometheus&logoColor=white" alt="Prometheus"/></a>
<a href="https://jaeger.fileinnout.com/search?end=1781757710987000&limit=20&lookback=1h&maxDuration&minDuration&service=jaeger-all-in-one&start=1781754110987000" target="_blank" rel="noopener noreferrer"><img src="https://img.shields.io/badge/Jaeger-66CFE3?style=for-the-badge&logo=jaeger&logoColor=black" alt="Jaeger"/></a>
<a href="https://kiali.fileinnout.com/kiali/console/mesh?duration=300&refresh=60000&meshLayout=dagre" target="_blank" rel="noopener noreferrer"><img src="https://img.shields.io/badge/Kiali-466BB0?style=for-the-badge&logo=istio&logoColor=white" alt="Kiali"/></a>
<a href="https://dashboard.fileinnout.com" target="_blank" rel="noopener noreferrer"><img src="https://img.shields.io/badge/Kubernetes_Dashboard-326CE5?style=for-the-badge&logo=kubernetes&logoColor=white" alt="Kubernetes Dashboard"/></a>
<a href="https://swagger.fileinnout.com/" target="_blank" rel="noopener noreferrer"><img src="https://img.shields.io/badge/Swagger-85EA2D?style=for-the-badge&logo=swagger&logoColor=black" alt="Swagger"/></a>
</div>

<hr/>

<h2 id="배포-서버">서비스 도메인 / 배포 서버</h2>

<p>OCI 단일 노드(k3s) 위에서 ingress-nginx로 라우팅되는 배포 서버 목록입니다. (TLS 인증서: <code>*.fileinnout.com</code>)</p>

<table>
<thead>
<tr>
<th>DNS</th>
<th>역할</th>
<th>스택 / 비고</th>
</tr>
</thead>
<tbody>
<tr>
<td><a href="https://grafana.fileinnout.com" target="_blank" rel="noopener noreferrer">grafana.fileinnout.com</a></td>
<td>메트릭 시각화 대시보드</td>
<td>Grafana · Node Exporter Full 등 · 익명 Viewer 공개</td>
</tr>
<tr>
<td><a href="https://prometheus.fileinnout.com" target="_blank" rel="noopener noreferrer">prometheus.fileinnout.com</a></td>
<td>메트릭 수집 / 쿼리</td>
<td>Prometheus · PromQL · <code>/targets</code> 스크랩 상태</td>
</tr>
<tr>
<td><a href="https://jaeger.fileinnout.com" target="_blank" rel="noopener noreferrer">jaeger.fileinnout.com</a></td>
<td>분산 트레이싱</td>
<td>Jaeger all-in-one · Istio 텔레메트리 추적</td>
</tr>
<tr>
<td><a href="https://kiali.fileinnout.com/kiali" target="_blank" rel="noopener noreferrer">kiali.fileinnout.com</a></td>
<td>서비스 메시 관측</td>
<td>Kiali · Istio mesh 토폴로지 · anonymous view-only</td>
</tr>
<tr>
<td><a href="https://dashboard.fileinnout.com" target="_blank" rel="noopener noreferrer">dashboard.fileinnout.com</a></td>
<td>쿠버네티스 클러스터 관리 UI</td>
<td>Kubernetes Dashboard · k3s 워크로드/리소스 조회</td>
</tr>
<tr>
<td><a href="https://swagger.fileinnout.com/" target="_blank" rel="noopener noreferrer">swagger.fileinnout.com</a></td>
<td>API 명세 / 테스트</td>
<td>springdoc Swagger UI · 백엔드 OpenAPI 문서</td>
</tr>
</tbody>
</table>

<hr/>

<h2 id="서비스-시나리오">서비스 시나리오 및 기능 데모</h2>

<p>FileInNOut의 주요 기능을 시나리오별로 정리했습니다. 각 항목을 펼쳐 상세 흐름과 데모 화면을 확인할 수 있습니다.</p>

<details>
<summary>1. 사용자 인증 (회원가입 및 로그인)</summary>
<div align="center">
<img src="./images/user_auth.gif" width="850" alt="user auth demo" />
<p>회원가입, 로그인, OAuth 기반 인증과 토큰 기반 세션 흐름을 지원합니다.</p>
</div>
</details>

<details>
<summary>2. 파일 및 문서 관리</summary>
<div align="center">
<img src="./images/file.gif" width="850" alt="file docs demo" />
<p>파일 트리 구조 안에서 폴더/파일을 관리하고, 문서(Page)를 생성해 연결된 작업 흐름을 제공합니다.</p>
</div>
</details>

<details>
<summary>3. 실시간 채팅</summary>
<div align="center">
<img src="./images/chat.gif" width="850" alt="chat demo" />
<p>텍스트, 이미지, 파일 메시지를 기반으로 팀원과 실시간 소통할 수 있으며, 읽음 상태와 알림 흐름을 함께 제공합니다.</p>
</div>
</details>

<details>
<summary>4. 실시간 문서 편집기</summary>
<div align="center">
<img src="./images/editor.gif" width="850" alt="editor demo" />
<p>블록 기반 에디터와 실시간 동시 편집 기능을 통해 협업 문서 작업을 지원합니다.</p>
</div>
</details>

<details>
<summary>5. 그룹, 초대, 공유</summary>
<div align="center">
<img src="./images/group.gif" width="850" alt="editor demo" />
<p>사용자 간 연결 요청, 그룹 생성, 그룹 초대, 파일/채팅/워크스페이스 공유 기능을 통해 협업 대상을 유연하게 구성할 수 있습니다.</p>
</div>
</details>

<details>
<summary>6. 알림 서비스</summary>
<div align="center">
<img src="./images/notification.gif" width="850" alt="editor demo" />
<p>실시간 알림으로 초대, 채팅, 요청 상태를 빠르게 확인할 수 있으며, PortOne 기반 결제를 통해 스토리지 확장 흐름을 제공합니다.</p>
</div>
</details>
