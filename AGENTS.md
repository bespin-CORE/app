# AGENTS.md (app 레포)

AI 도구(Claude Code, Codex, Cursor, Copilot 등)가 읽는 app 레포지토리(`bespin-CORE/app`) 표준 규칙입니다.
각 레포지토리 루트에 `AGENTS.md`라는 이름으로 배치하여 사용하며, `CLAUDE.md`에는 `@AGENTS.md` 한 줄만 유지합니다.
- 구성: 공통 규칙(A1~A12) + app 레포 세부 규칙(B1).
- 기준: 2026-11-30 팀 거버넌스 및 멀티클라우드 아키텍처 확정안(Internal ALB HTTPS 443, HikariCP `db.m6i.large` 사이징, 세션 모드 분리 반영). DR은 **Pilot Light** 모델을 채택합니다.
- 이 파일은 30,000바이트 이하의 안전한 크기를 유지하여 AI 모델의 토큰 초과 및 꼬리 잘림을 방지합니다.

---

# 공통

## A1. 프로젝트 개요

- **시스템 정의**: VetCore는 Spring PetClinic 기반 동물병원 희귀질환 특화 진료 예약 및 DR 플랫폼입니다. AWS 서울 리전(`ap-northeast-2`)이 주(Primary), GCP 서울 리전(`asia-northeast3`)이 DR Standby인 멀티클라우드 액티브-스탠바이(Pilot Light) 아키텍처를 채택합니다.
- **레포지토리 3개 분리 체제**:
  - `app` (`bespin-CORE/app`): Spring Boot 소스, SQL 초기화 스크립트(`schema.sql`·`data.sql`), WEB Nginx Dockerfile, 단위/통합 테스트, GitHub Actions CI 명세. (Terraform 및 K8s 매니페스트 제외)
  - `gitops` (`bespin-CORE/gitops`): Kustomize base·overlay(`aws-prod`, `gcp-prod`), Argo CD app-of-apps, ExternalSecret, 복귀용 1회 덤프·복원 CronJob(`suspend: true`), GKE 주 1회 점검 CronJob. (인프라 리소스, 앱 코드 제외)
  - `infra` (`bespin-CORE/infra`): Terraform IaC(`bootstrap/`, `envs/`, `modules/`), tfvars 예시, plan CI, Makefile. (실제 tfvars, state, plan 파일 제외)
- **문서 원본 위치 (SSOT)**:
  - 이슈 및 일정: GitHub Projects `CORE-Final`
  - 의사결정·회의록·런북·거버넌스: Notion
  - 코드 및 엔지니어링 규칙: 각 레포지토리의 독립된 `AGENTS.md`
- **AI 경계 제약**: AI는 작업 중인 `app` 레포지토리 경계 밖의 파일(Terraform HCL, K8s 매니페스트 등)을 직접 생성하거나 수정하지 않습니다. 인프라 또는 배포 매니페스트 변경이 필요할 경우 변경 내용과 영향도를 요약하여 작업자에게 인계합니다.

## A2. 인프라 규칙 – 네이밍

- **명명 기본형 (AWS·GCP 공통)**: `vetcore-<cloud>-<env>-<zone>-<tier>-<resource>[-<role>|-<az>]`
  - `cloud`: `aws` / `gcp`
  - `env`: `prod` (단일 운영 환경 `prod` 통일)
  - `zone`: `pub`(퍼블릭) / `pri`(프라이빗) / `sec`(데이터·보안)
  - `tier`: `web` / `app` / `db` / `cmn`
  - 리소스 약어: `vpc`, `subnet`, `nat`, `vgw`, `cgw`, `vpn`, `alb`, `tg`, `cf`, `vpco`, `eks`, `gke`, `rds`, `sql`, `redis`, `ecr`, `ar`, `s3`, `gcs`, `kms`, `sm`, `sg`, `iam`
  - 32자 제한 단축형: `vetcore-<cloud>-<env>-pri-web-alb` (내부 ALB: `vetcore-aws-prod-pri-web-alb`, 28자), GCP SA: `vetcore-<env>-<role>` (6~30자).
- **이미지 및 K8s 리소스 명명**:
  - ECR / Artifact Registry: `vetcore/was`, `vetcore/web`
  - 이미지 태그: Git 커밋 SHA 7자리 불변 태그 (예: `vetcore/was:1a2b3c4`)
  - K8s Service: `vetcore-was`, `vetcore-web`

## A3. 인프라 규칙 – 태그/라벨

- GCP 라벨 제약 및 OpsNow 비용 관제 호환을 위해 **키는 소문자 snake_case, 값은 소문자·숫자·_·- 허용** (AWS `Name` 태그 키만 대문자 예외, `cost_center=cc-vetcore-01` 등 하이픈 허용).
- 필수 11대 태그:
  - `project`: `vetcore`
  - `env`: `prod`
  - `cloud`: `aws` / `gcp`
  - `dr_role`: `primary` / `standby`
  - `team`: `devops`
  - `owner`: 담당자 또는 팀 식별자 (기본값: `platform-team`)
  - `cost_center`: `cc-vetcore-01`
  - `managed_by`: `terraform` / `argocd` / `manual`
  - `tier`: `web` / `app` / `db` / `cmn`
  - `lifecycle`: `permanent` / `test` (HCL 변수명은 `lifecycle_tag`)
  - `part`: `network` / `k8s` / `app` / `data` / `cicd` (app 레포지토리는 기본 `app`)

## A4-A5. 인프라 IaC 규칙 (참조 안내)

- Terraform IaC 코드 및 원격 State 관리는 `bespin-CORE/infra` 레포지토리에서 전담합니다.
- 세부 인프라 프로비저닝, 4개 루트(`bootstrap/aws`, `bootstrap/gcp`, `envs/aws-prod`, `envs/gcp-prod`) + 18개 Child Module(`naming` 1·`aws` 10·`gcp` 7; `eks`/`iam`/`pod-identity`·`gke` 포함) 구조, State 잠금, 적용 순서는 infra 레포지토리 루트의 `AGENTS.md`를 참조합니다.

## A6. 배포 및 승인 거버넌스 규칙

- **CI 파이프라인 (GitHub Actions)**:
  - **현행 CI (`.github/workflows/gradle-build.yml`)**: `main` 대상 PR 생성 및 `main` push 시 Gradle 빌드와 단위/통합 테스트(`./gradlew build`)를 자동 실행합니다.
  - **목표 CI/CD (후속 구현 예정)**: AWS OIDC 역할 및 GCP WIF(Workload Identity Federation) 기반 Keyless 인증(정적 장기 키 전면 배제)과 레지스트리 구성이 완료된 후 별도 워크플로로 추가합니다. `main` 머지 시 컨테이너 이미지 빌드 ➔ **Amazon ECR 및 GCP Artifact Registry 동시 푸시 (동일 커밋 SHA 7자리 태그 + Digest 고정)** ➔ CI가 `gitops` 레포지토리 `overlays/aws-prod`·`overlays/gcp-prod` 이미지 태그 갱신 PR을 생성하며, **사람 1명 승인** 후 반영합니다.
- **CD 파이프라인 및 배포 전략**: 모든 클러스터 배포는 `gitops` 레포지토리와 Argo CD로만 수행하며(`kubectl apply/edit` 직접 수정 금지), 운영 배포는 **WEB `Rolling Update` + WAS `Argo Rollouts` 파드 비율 기반 Canary**를 표준으로 합니다.
- **PR 승인 기준 (1인 승인)**:
  - CODEOWNERS 파일은 별도로 운영하지 않으며, PR 작성자가 해당 파트 부담당을 리뷰어로 직접 지정합니다.
  - `app` 레포지토리 PR은 **필수 승인 1명**으로 운영하여 개발 생산성을 확보합니다.
- **[DR 긴급 수동 조치 예외]**: 장애 선언 후 Notion DR 런북에 명시된 절차에 한해 사람이 수동 조작을 수행할 수 있으며, 24시간 이내에 Git에 반영하여 드리프트를 해소합니다.

## A7. 보안 규칙

- 소스코드, 설정 파일, 평문 `.env`에 비밀번호 및 API 키 하드코딩을 절대 금지합니다.
- **시크릿 관리**:
  - DB 비밀번호(`vetcore-db-app`), Gmail 앱 비밀번호(`vetcore-mail`), ElastiCache Valkey 접속 정보(`vetcore-redis`, AWS 전용)는 AWS Secrets Manager 및 GCP Secret Manager를 통해 안전하게 관리합니다.
  - 비밀번호 저장소 이름은 AWS(`vetcore/prod/db/app`, `vetcore/prod/mail`, AWS 전용 `vetcore/prod/redis`)와 GCP(`vetcore-prod-db-app`, `vetcore-prod-mail`)로 경로 구분자(`/` vs `-`)가 다르며, External Secrets Operator(ESO)가 생성하는 K8s Secret 이름(`vetcore-db-app`, `vetcore-mail`)만 동일하게 바인딩하여 애플리케이션의 클라우드 중립성을 보장합니다.
- **Actuator 포트 분리 및 DR 헬스체크 (`/dr-health`)**:
  - Actuator는 관리 포트로 분리(`management.server.port=8081`)하여 Ingress/외부 LB에 노출하지 않으며, AWS EKS 내부 `Prometheus Agent + VictoriaMetrics + vmalert(+ Alertmanager) + Grafana`(GCP는 `Cloud Monitoring` 단독 사용, OTel은 1차 제외·2단계 분산 트레이싱 확장) 관제를 위해 `health,info,prometheus`만 내부 8081 포트에 개방합니다 (`build.gradle`에 `micrometer-registry-prometheus` 포함; GitOps `NetworkPolicy`로 `:8081` 제한; EKS 앱 파드 `stdout` 로그는 Fluent Bit으로 CloudWatch Logs 14~30일 보관).
  - **Route 53 전용 DR 헬스체크 경로 (`/dr-health`) 및 K8s 프로브 연동**:
    ```properties
    # Route 53 DR 헬스체크 (Primary DB 쓰기 가능 여부 판별)
    management.endpoint.health.group.dr.include=db,dbWritable
    management.endpoint.health.group.dr.additional-path=server:/dr-health

    # K8s WAS Readiness 프로브 연동 (GitOps 인계 규격: db 대신 dbConnectivity, valkey 모드는 redis 추가)
    management.endpoint.health.group.readiness.include=readinessState,dbConnectivity
    ```
  - **`dbWritable` 구현 요건**: 승격 전 읽기 전용 DB(Cloud SQL)를 걸러내기 위해 `SELECT @@global.read_only = 0` (MySQL 동등 비교 `=` 사용)을 검증하여 **쓰기 가능한 Primary DB일 때만 `UP`이 되도록** 구성합니다.
  - **참고**: RDS Multi-AZ 장애 조치(Failover) 시 수십 초간 일시적으로 쓰기가 불가능해질 수 있으나, Route 53 헬스체크 임계치(30초 × 3회 = 90초) 설정으로 일시적 순단에 의한 오탐 알람을 방어합니다.
  - Nginx WEB이 `/dr-health`를 WAS(`vetcore-was:8080`)로 전달하고 Spring Security는 이 경로만 `permitAll`합니다.
  - **헬스체크 전용 도메인(`health-aws`) 및 `Forwarded-Proto` 처리**: Route 53 헬스체크가 `<배포>.cloudfront.net`으로 호출하면 CloudFront ➔ ALB 구간 TLS/Host 불일치로 `502`가 발생하므로, 헬스체크 대상은 **`health-aws.<도메인>/dr-health` 고정 레코드**(서울 ACM 및 `us-east-1` CloudFront ACM SAN 모두 포함)로 분리합니다. 내부 ALB는 서울 ACM 기반 HTTPS `443` 단독 종단(`https-only`)으로만 운영하며, `nginx.conf`에서 `$http_x_forwarded_proto`를 사용하는 이유는 ALB가 TLS 종단 후 전달한 `X-Forwarded-Proto`(`https`) 값을 그대로 WAS에 넘기기 위함입니다. WAS는 `server.forward-headers-strategy=native`를 적용해 `Location: http://` 리다이렉트 루프를 방지하며, 운영 프로필(`mysql`, `gcp-prod`)은 세션 쿠키 `Secure`·`HttpOnly` 플래그를 강제합니다.

## A8. DR 규칙 (Pilot Light)

- **DR 아키텍처**: 평시 AWS 메인 운영, GCP는 데이터 실시간 복제(DMS) + GKE Standard 시스템 노드 1대 대기(주 1회 Pilot Light 점검 CronJob으로 이미지 풀링·시크릿 주입·파드 기동 무결성 검증, 앱 Deployment는 `replicas: 0` 유지).
- **Route 53 2-헬스체크 수동 전환 및 CloudFront 1차 점검 페이지 (`Q39`)**:
  - **Primary 및 장애 1차 노출**: AWS ALB는 프라이빗 서브넷 전용 내부(Internal) ALB로 두고 CloudFront VPC Origins(`https-only`)로만 연결합니다. 백엔드/ALB 장애(`500/502/503/504`) 시 Route 53이 90초 후 자동 우회하지 않고 CloudFront `CustomErrorResponses`가 즉시 S3 점검 페이지(`503`)를 노출합니다.
  - **헬스체크 2분할 (`Q39`)**: (1) **알람용**(`health-aws.<도메인>/dr-health`, HTTPS, 30초×3회, `Managed-CachingDisabled`)은 레코드에 붙이지 않고 `CloudWatch Alarm ➔ SNS ➔ Slack` 경보 전용으로만 사용합니다. (2) **전환용**은 Primary 페일오버 레코드에 부착하되 **평소 `disabled = true`**(항상 정상 판정 ➔ 자동 우회 차단)로 두며, DR 확정 시 지휘(①)가 **`invert_healthcheck = true`로 반전**해 GCP LB로 수동 전환합니다.
  - **Secondary (GCP LB)**: **헬스체크를 절대 걸지 않습니다** (공지 페이지 헬스체크 불가로 인한 오판 회귀 방지).
- **Spring Boot GCP 배포 프로필 (`gcp-prod`)**:
  - `spring.sql.init.mode=never` (Cloud SQL이 복제 상태이므로 SQL 초기화 실행 차단)
  - **캐시 비활성화 (`spring.cache.type=none`)**: ElastiCache Valkey 미프로비저닝 대응, DB 직결
  - **세션 저장소 표준 (AWS = Valkey 전담 / GCP DR = 인메모리)** (`SessionModeEnvironmentPostProcessor` 제어):
    - **AWS 운영 표준 (`vetcore.session.mode=valkey`)**: `Spring Session Data Redis` + ElastiCache Valkey로 운영 세션과 `vets` 캐시를 함께 관리합니다(`spring.session.data.redis.repository-type=indexed`, `configure-action=none`, JDBC 세션 제외). `VALKEY_HOST` 미설정 또는 `PING` 실패 시 `ValkeySessionValidator`가 기동을 차단(Fail-Fast)하며 Readiness에 `redis`를 포함합니다. *(로컬·Valkey 구축 전 테스트용으로만 `jdbc` 모드를 유지)*
    - **GCP DR (`vetcore.session.mode=memory`, `application-gcp-prod.properties` 고정)**: Valkey가 없으므로 `SessionModeEnvironmentPostProcessor`가 Redis·JDBC 세션 자동 구성을 모두 제외하고 인메모리 세션(`management.health.redis.enabled=false`) + GCP 외부 LB 쿠키 어피니티 + WAS Service `sessionAffinity: ClientIP`로 동작합니다(전환 후 재로그인 필요).
  - **스케줄러 및 메일 활성화(`true` 고정) / 대기 메일 인계**: 평시 `gcp-prod`는 `replicas: 0`이므로 `vetcore.scheduling.enabled=true`·`VETCORE_MAIL_ENABLED=true`로 고정해 DR 전환 절차를 단순화하고(부하 테스트 시에만 `false`), 시크릿 누락을 사전 점검합니다. DR 전환 시에는 `AWS WAS 0 ➔ RDS SG 차단 ➔ DMS 지연 0 확인 ➔ Cloud SQL 승격 ➔ GKE 기동` 순서를 지켜 기존 `PENDING` Outbox 메일(저장 본문·토큰 유지)을 이어서 발송합니다(중복 1회 허용).

## A9. 비용 규칙 (FinOps)

- 로컬 테스트 및 개발 시 불필요한 클라우드 리소스 생성을 금지하고 `docker-compose.local.yml`을 우선 활용합니다.
- 테스트용 클라우드 리소스 생성 시 `lifecycle = test` 태그를 부여하고 당일 회수합니다.

## A10. AI 권한 (3단계)

- **① 항상 하기**:
  - 생략 주석(`// ... existing code ...`) 절대 금지 및 전체 코드 출력.
  - 메서드 시그니처 변경 시 호출부 및 단위/통합 테스트 동시 수정.
  - 소스코드 및 설정 변경 시 이유와 영향 범위 요약 작성.
- **② 먼저 묻기 (사전 승인)**:
  - `build.gradle` 신규 의존성 추가.
  - `schema.sql` 또는 `data.sql` 스크립트 수정.
  - 외부 API 입출력 스펙 변경 및 prod 프로파일 설정 변경.
- **③ 하지 않기 (사람 또는 CI 전용 도구가 직접 수행)**:
  - `main` 브랜치 직접 push, `git push --force`, `rm -rf`.
  - 평문 시크릿 출력 및 커밋.
  - Terraform 및 kubectl 배포 명령 직접 실행.

## A11. 작업 후 확인 (DoD 체크리스트)

AI는 작업 범위에 해당하는 검사를 반드시 수행하고 결과를 완료 보고에 명시합니다:
- Java 소스·설정 변경: `./gradlew clean check` 통과 (단위 테스트 + Checkstyle)
- Dockerfile 변경: `docker build -f docker/web/Dockerfile .` 및 `docker build -f docker/was/Dockerfile .` 검증
- 생략 주석 및 신규 `TODO` 부재 확인

## A12. 참고 문서

- `app` 레포 루트: `CONTRIBUTING.md`
- Notion: 아키텍처 결정 레코드(ADR), DR 페일오버 런북, 거버넌스 가이드라인, 네이밍·태그 규칙
- GitHub Projects: `CORE-Final`

---

# app 레포

## B1. app 레포 세부 개발 표준

- **기반 프레임워크**: `spring-projects/spring-petclinic` (Spring Boot 4.x, Java 17 LTS, Thymeleaf, Spring Data JPA, MySQL 8.4 LTS 지원).
- **원본 패키지 경로 보존**: **`org.springframework.samples.petclinic`**(`owner/`, `vet/`, `system/`, `model/`)를 보존하며 신규 비즈니스 기능은 동일 패턴으로 도메인 패키지(`reservation/`, `account/`)를 추가합니다.
- **디렉터리 구조 및 파일 관리**:
```text
bespin-CORE/app/
├── src/main/java/org/springframework/samples/petclinic/
│   ├── owner/, vet/, system/, model/     # 원본 도메인 + SessionModeEnvironmentPostProcessor, ValkeySessionValidator, DbWritableHealthIndicator
│   └── reservation/, account/            # 신규 도메인 패키지
├── src/main/resources/
│   ├── application.properties            # 공통 설정 (H2 로컬 기본, forward-headers=native, 기본 캐시 none, vetcore.session.mode 설정)
│   ├── application-mysql.properties      # AWS 운영 프로파일 (Valkey 세션·캐시 연동, HikariCP db.m6i.large 사이징, 쿠키 Secure/HttpOnly)
│   ├── application-gcp-prod.properties   # GCP DR 프로파일 (캐시·SQL 초기화 끔, vetcore.session.mode=memory, 스케줄러 켬, HikariCP 사이징, 쿠키 Secure/HttpOnly)
│   ├── db/mysql/                         # schema.sql 및 data.sql (초기화 및 시드 데이터)
│   └── templates/                        # Thymeleaf 뷰 템플릿
├── docker/
│   ├── web/                              # WEB Nginx 이미지 (Dockerfile, nginx.conf)
│   └── was/                              # WAS 이미지 (Dockerfile, 경량 JRE 실행; OTel Java Agent는 1차 제외, 2단계 확장 시 검토)
├── .github/workflows/                    # GitHub Actions CI 파이프라인
├── build.gradle                          # 빌드 명세 및 의존성
├── docker-compose.local.yml              # 로컬 개발용 MySQL 8.4 + Valkey(Redis 호환)
└── .env.example                          # 로컬 환경변수 템플릿
```
- **로컬 개발 환경 기준**: 빠른 단위 테스트 및 로컬 구동은 내장 H2 DB(`application.properties`)를 기본 프로파일로 사용하며, 실 컨테이너 연동, 동시성 검증 및 쿼리 테스트 시에는 `docker-compose.local.yml`의 MySQL 8.4 및 Valkey(Redis 호환) 환경을 실행하여 검증합니다.
- **원본 Maven 및 불필요 파일 정리**: 레거시 Maven 파일(`pom.xml`, `mvnw`, `.mvn/`) 및 `k8s/` 폴더는 제거 완료되었으며 Gradle 단일 빌드(`./gradlew clean check`)를 사용합니다.
- **세션, 캐시 및 DB 커넥션 풀 (`HikariCP`)**:
  - AWS 운영 세션·캐시는 **`Spring Session Data Redis` + ElastiCache Valkey(`VETCORE_SESSION_MODE=valkey`)**를 표준으로 하며, `spring.session.data.redis.configure-action=none` 및 `repository-type=indexed`를 적용합니다(`jdbc`는 Valkey 미구축 로컬/초기 검증용으로만 유지). GCP DR(`gcp-prod`)은 `memory` 모드를 사용합니다.
  - 애플리케이션 캐시(`vets`)는 `valkey` 모드에서 `spring.cache.type=redis`(TTL `10m`, prefix `vetcore:cache:`)를 사용하고 `CacheErrorHandler`로 캐시 장애 시 DB 조회로 폴백하며, `jdbc`/`memory`(`gcp-prod`) 모드에서는 `spring.cache.type=none`으로 끕니다. 예약 잔여 정원 데이터는 캐시를 배제하고 DB 직접 조회를 원칙으로 합니다.
  - **HikariCP 커넥션 풀 사이징**: 운영 RDS(`db.m6i.large`, 2 vCPU / 8 GiB RAM) 기준 KEDA 최대 파드 + Canary Surge(`13`파드 × `10` = `130`)가 DB 코어 경합을 유발하지 않도록 `maximum-pool-size=10`, `minimum-idle=10`, `connection-timeout=3000`, `validation-timeout=2000`, `max-lifetime=1800000`, `keepalive-time=300000`, `leak-detection-threshold=60000`을 기본값으로 두고 `${HIKARI_*}` 환경변수 재정의를 허용합니다.
- **메일 서비스 환경변수 및 도메인 연동 규격** (`docs/operations/domain-change.md` 기준):
  - 소스코드 내 서비스 도메인 하드코딩을 금지하며, 도메인 변경 시 Docker 이미지 재빌드 없이 배포 ConfigMap 환경변수만 갱신하고 파드를 재시작합니다.
  - `VETCORE_MAIL_BASE_URL`: 인증 링크(`/verify-email?token=...`) 및 비밀번호 재설정 링크(`/password/reset?token=...`) 기준 주소. `VETCORE_MAIL_ENABLED=true`일 때 **`http://`는 `localhost`·`127.0.0.1`만 허용되며 실제 서비스 도메인·CloudFront는 반드시 `https://` 절대 URL**이어야 합니다(위반 또는 `MAIL_USERNAME`/`MAIL_PASSWORD` 누락 시 `MailConfiguration` 기동 실패).
  - `VETCORE_MAIL_DOMAIN`: 선택 항목으로, 비워 두면(`""`) `VETCORE_MAIL_BASE_URL`에서 호스트명을 자동 추출해 메일 `Message-ID` 헤더 및 SMTP `EHLO`에 사용합니다.
  - JMeter 대규모 부하 테스트 시 메일 발송 지연 및 할당량 초과 방지를 위해 `VETCORE_MAIL_ENABLED=false`로 모의(Mock) 처리할 수 있도록 구현합니다.
- **동시성 제어 및 예약 마감**:
  - 예약 정원 마감 시 Redis 분산 락 대신, **DB 조건부 원자적 UPDATE** 단일 쿼리를 적용하여 초과 예약 0건을 보장합니다:
    ```sql
    UPDATE reservation_slot SET remaining = remaining - 1 WHERE id = :slotId AND remaining > 0;
    ```
    *(슬롯 잔여석 칼럼명은 **`remaining`** 단일 명칭으로 고정합니다)*
  - 조건부 UPDATE와 예약 INSERT를 단일 트랜잭션으로 묶고, 영향받은 행(affected rows)이 0이면 마감 예외를 발생시켜 롤백합니다.
  - **중복 예약 및 취소 정책**: MySQL 8.4는 조건부 인덱스(예: `WHERE status='RESERVED'`)를 직접 지원하지 않습니다. 따라서 활성 예약의 중복을 방지하기 위해 다음 두 가지 방안 중 하나를 확정하여 적용합니다 [팀 결정 필요]:
    - **방안 1 (가상 생성 칼럼 활용)**: 가상 생성 칼럼(Virtual Generated Column) `active_reservation_slot = (CASE WHEN status = 'RESERVED' THEN slot_id ELSE NULL END)`을 선언하고 `(user_id, active_reservation_slot)`에 복합 UNIQUE 인덱스 부여 (MySQL의 NULL 값 UNIQUE 중복 체크 제외 표준 동작 활용).
    - **방안 2 (취소 시 행 물리 삭제)**: `(user_id, slot_id)`에 일반 UNIQUE 인덱스를 적용하고, 예약 취소 시 행을 물리 삭제(`DELETE`) 처리 (취소 이력은 별도 감사 로그 테이블에 기록).
    - 예약 취소 시 잔여석 복구(`remaining = remaining + 1`)와 취소 처리는 단일 트랜잭션으로 보장합니다.
- **DB 스키마 초기화 및 형상 관리**:
  - Flyway는 사용하지 않으며 Spring Boot 기본 `spring.sql.init` 메커니즘을 사용합니다.
  - `src/main/resources/db/mysql/schema.sql` (테이블 DDL) 및 `data.sql` (초기 기준 데이터)을 단일 진실로 유지합니다.
  - **운영 배포 및 초기화 절차**: 애플리케이션 코드 내 `application-mysql.properties`는 기본 `spring.sql.init.mode=never`로 안전하게 유지합니다. 최초 프로비저닝 시 1회 스키마 초기화는 동시 실행 충돌을 방지하기 위해 GitOps 매니페스트(`overlays/aws-prod`)에서 **replicas를 1로 축소**하고 환경변수 `SPRING_SQL_INIT_MODE=always`를 1회성으로 주입하여 배포합니다. 초기화 완료 확인 즉시 replicas를 정상 복원하고 `never`로 롤백합니다 (담당: ⑤·④). 또한 RDS 스키마가 생성된 이후에 GCP DMS 복제 태스크가 시작되어야 하므로 **'GitOps 1회 초기화 완료 ➔ DMS 복제 기동'**의 선후 관계를 엄수합니다.
  - GCP DR 환경(`application-gcp-prod.properties`): AWS RDS의 DDL/DML이 DMS로 실시간 복제되므로, 읽기 전용 복제본(Cloud SQL) 충돌을 차단하기 위해 처음부터 `spring.sql.init.mode=never`를 고정 적용합니다.
  - **K8s WAS Readiness 프로브 연동 (GitOps 인계 규격)**: readiness 그룹에는 `db` 검사를 **넣지 않고** `dbConnectivity`를 넣습니다 (`management.endpoint.health.group.readiness.include=readinessState,dbConnectivity`, `valkey` 모드는 `SessionModeEnvironmentPostProcessor`가 `redis`를 추가). `db` 검사는 풀에서 커넥션을 빌려야 해서, 부하로 HikariCP 풀이 고갈되면 모든 파드에서 동시에 실패해 정상 파드가 한꺼번에 엔드포인트에서 빠지는 연쇄 장애가 발생합니다 (2026-12-06 k6 2차 부하 테스트). `dbConnectivity`(`DbConnectivityHealthIndicator`)는 커넥션을 빌리지 않고 풀 상태만 읽어, 풀 포화(커넥션 존재)는 `UP`, **이 파드의 커넥션이 0개인 상태가 유예 시간(`VETCORE_DB_CONNECTIVITY_GRACE`, 기본 30s) 이상 지속**될 때만 `DOWN`으로 해당 파드만 분리합니다. 리전 단위 DB 장애 감지는 `/dr-health`(`db,dbWritable`)가 담당합니다.
  - 스키마 변경 시 반드시 PR을 통해 데이터 파트(④)와 사전 검토를 수행합니다.
- **컨테이너 이미지 빌드**:
  - WAS: Multi-stage 빌드 (JDK 17 빌드 ➔ JRE 경량 실행, Non-Root 사용자 실행; OTel Java Agent는 1차 제외, 2단계 분산 트레이싱 확장 시 검토).
  - WEB: Nginx Multi-stage 빌드. 정적 에셋 직접 응답, `/dr-health` 및 비즈니스 요청은 `vetcore-was:8080`으로 프록시.
