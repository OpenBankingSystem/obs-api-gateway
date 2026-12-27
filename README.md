# OBS API Gateway

Spring Cloud Gateway Server WebFlux для клієнтських OBS API. Java 25, Spring Boot 4.0.8, Spring Cloud 2025.1.3. Застосунок не має власної БД й використовує спільний модуль `obs-tls`. Gateway зберігає URI, Bearer токени, cookies, CSRF та idempotency headers; авторизацію виконують downstream сервіси.

## Архітектура DDD

Домен gateway — публікація API сервісів та розмежування клієнтської й backoffice аудиторій. Модель і сценарій маршрутизації незалежні від Spring, Reactor і Netty:

```text
ua.obs.gateway
├── domain
│   ├── model       # GatewayAudience, BackendService, GatewayRoute, UpstreamOrigin, RouteTransport
│   └── service     # GatewayRoutingPolicy: allowlist маршрутів для кожної аудиторії
├── application
│   ├── model       # ResolvedGatewayRoute
│   ├── port        # UpstreamDirectory: порт отримання адрес сервісів
│   └── service     # GatewayRoutingService: політика + адреси → готові маршрути
├── infrastructure
│   ├── config      # Spring wiring, properties, CORS, адаптер UpstreamDirectory
│   └── gateway     # Spring Cloud Gateway routes та вихідні HTTP headers
└── web
    ├── filter      # Вхідні headers, request id, обмеження тіла запиту
    └── error       # Перетворення транспортних помилок на JSON
```

`domain` залежить лише від JDK та власної моделі; `application` — від домену й власних портів. `web` отримує параметри через composition root і не залежить від `infrastructure`. `ConfiguredUpstreamDirectory` реалізує порт із налаштувань deployment, а `SpringGatewayRoutes` перетворює результат сценарію на Spring predicates. Набір опублікованих шляхів змінюється у `GatewayRoutingPolicy`, адреси — через змінні середовища.

Обʼєкти маршрутів та origin незмінні й перевіряють свої інваріанти. Домен банкінгу, сесії та права користувачів належать відповідним downstream сервісам. У Java-коді використовуються явні типи. Maven-тести перевіряють напрямок залежностей у bytecode та декларації локальних змінних через Java compiler API.

## Локальний запуск

Для всіх профілів потрібні Maven 3.9+ та JDK 25 із SunJSSE і `X25519MLKEM768`. У гілці Java 25 підтримка є [з версії 25.0.5](https://www.oracle.com/java/technologies/javase/25all-relnotes.html). Якщо провайдер не підтримує цю групу або її вимкнули, Gateway зупиняється до старту Spring. Скрипт перевірки встановлює [спільний модуль TLS](../obs-tls/README.md). Для прямої збірки спочатку виконайте `mvn -f ../obs-tls/pom.xml install`.

```bash
./scripts/verify.sh
./scripts/dev-certificates.sh
cp .env.example .env
set -a
. ./.env
set +a
java -jar target/obs-api-gateway-0.1.0-SNAPSHOT.jar
```

Скрипт генерує локальний CA і серверний сертифікат RSA-3072 на 7 діб у `.local/tls/` із SAN `localhost`, `127.0.0.1`, `::1`. Він не перезаписує матеріали. Для оновлення виберіть новий каталог та передайте нові PEM-файли через `GATEWAY_TLS_CERTIFICATE` і `GATEWAY_TLS_PRIVATE_KEY`. Зберігайте закриті ключі поза Git.

### Гібридний TLS 1.3

Типово HTTPS слухає `127.0.0.1:8443`. Клієнт має підтримувати TLS 1.3 та обмін ключами [X25519MLKEM768](https://openjdk.org/jeps/527). Перехід на класичний обмін вимкнено. Сертифікат засвідчує автентичність сервера класичним підписом. Налаштування застосовується до вхідних HTTPS і WSS, зокрема у профілі `dev-stack`. Окремий management listener публікує лише health на loopback.

Перевірка через OpenSSL 3.5+ має показати `Verification: OK` та `Negotiated TLS1.3 group: X25519MLKEM768`. Повторіть з `-groups X25519` і окремо з `-tls1_2` без `-groups`. В обох випадках сервер має відхилити зʼєднання.

```bash
openssl s_client -connect 127.0.0.1:8443 -servername localhost -verify_hostname localhost \
  -CAfile .local/tls/ca.crt -verify_return_error -brief -tls1_3 -groups X25519MLKEM768 </dev/null
curl http://127.0.0.1:9088/actuator/health
```

Явний профіль `local` дозволяє HTTP на loopback для тестів. Профіль `mesh` дозволяє HTTP всередині pod, якщо зовнішній TLS завершується в Istio і звʼязок між проксі захищений обовʼязковим гібридним mTLS. Обидва профілі використовують порт 8088, якщо `GATEWAY_PORT` не задано. Сам Gateway не налаштовує Envoy. Параметри JSSE вхідного listener не змінюють TLS вихідних клієнтів. Не публікуйте HTTP-порт назовні.

### JWKS

Для `GATEWAY_AUDIENCE=client` отримуйте відкриті ключі підпису за `GET /.well-known/jwks.json`. Попередній шлях `GET /api/auth/jwks` залишається доступним. Gateway передає запит в Auth без Bearer, cookies та XSRF, видаляє `Set-Cookie` і зберігає вказаний Auth термін кешування успішної відповіді. Для інших відповідей діє `no-store`. Перевіряйте заздалегідь налаштовані issuer, audience, алгоритм і `kid`. Перевірки стану сесії та прав у сервісах залишаються обовʼязковими.

## Маршрути

Типова аудиторія — `GATEWAY_AUDIENCE=client`. Базовий шлях та його дочірні шляхи проксуються без переписування:

| Шлях | Upstream за замовчуванням | Змінна |
|---|---|---|
| `GET /.well-known/jwks.json`, `/api/auth/**` | `http://127.0.0.1:18080` | `GATEWAY_AUTH_URI` |
| `/api/{web,mobile}/v1/corporate/current/**` | `http://127.0.0.1:18082` | `GATEWAY_CORPORATE_URI` |
| `/api/{web,mobile}/v1/users/me/**` | `http://127.0.0.1:18083` | `GATEWAY_PROFILE_URI` |
| `/api/public/v1/account-opening/**` | `http://127.0.0.1:18087` | `GATEWAY_ONBOARDING_URI` |
| `/api/v1/accounts/**`, `/api/v1/account-policy/**` | `http://127.0.0.1:18088` | `GATEWAY_ACCOUNT_URI` |
| `/api/v1/cards`, `/api/v1/cards/issue`, `/api/v1/cards/{cardId}`, `/api/v1/cards/{cardId}/commands[/{commandId}]`, `/api/v1/stored-cards[/{token}]` | `https://localhost:18096` | `GATEWAY_CARDS_URI` |
| `/api/v1/payroll/projects`, `/api/v1/payroll/projects/{projectId}` та `employees`, `time-entries`, `reports`, `runs`, `documents` цього проєкту | `https://localhost:18097` | `GATEWAY_PAYROLL_URI` |
| `/api/v1/payments/**` | `http://127.0.0.1:18089` | `GATEWAY_PAYMENT_URI` |
| `/api/v1/statements/accounts/{accountId}/statement`, `…/statement/operations`, `…/statement.csv`, `/api/v1/statements/companies/summary`, `…/companies/operations` | `http://127.0.0.1:18100` | `GATEWAY_STATEMENT_URI` |
| `/api/v1/currency-exchange/rates`, `quote`, `grounds`, `orders/**` | `http://127.0.0.1:18101` | `GATEWAY_CURRENCY_EXCHANGE_URI` |
| `/api/v1/deposits/**` | `http://127.0.0.1:18106` | `GATEWAY_DEPOSIT_URI` |
| `/api/v1/budgets/**` | `http://127.0.0.1:18107` | `GATEWAY_BUDGET_URI` |
| `/api/v1/acquiring/**`, `/api/merchant/v1/payments[/{paymentId}]`, `/api/merchant/v1/customers/{customerId}/cards[/{cardId}]` (ключ магазину) | `http://127.0.0.1:18108` | `GATEWAY_ACQUIRING_URI` |
| `/api/v1/templates/**` | `http://127.0.0.1:18102` | `GATEWAY_TEMPLATE_URI` |
| `/api/v1/esign/**` | `http://127.0.0.1:18090` | `GATEWAY_ESIGN_URI` |
| `/api/{web,mobile}/v1/signature-matrices/current/**` | `http://127.0.0.1:18091` | `GATEWAY_SIGNATURE_MATRIX_URI` |
| `/api/client/v1/tickets/**`, `/api/v1/ticket-topics`, `/api/v1/ticket-types` | `http://127.0.0.1:18092` | `GATEWAY_TICKET_URI` |
| `/api/client/v1/realtime/**`, WebSocket `/ws` | `http://127.0.0.1:18093` | `GATEWAY_REALTIME_URI` |

Порти Auth, Corporate, Profile і Onboarding відповідають `obs-dev-stack`. Порти решти upstream — окремий локальний план адрес: сервіси потрібно запустити з цими портами або змінити URI. Gateway не запускає залежності; невідомі маршрути отримують 404. `/api/bank/**`, внутрішні gRPC, MFA, Anti-fraud, Access і downstream `/actuator/**` не маршрутизуються.

В Onboarding опубліковано лише `/api/public/v1/account-opening` та дочірні шляхи, для аудиторії `client`. Path, query, JSON тіло, Bearer сесії заявки та `Idempotency-Key` передаються без зміни. Банківський розгляд `/api/bank/v1/account-opening/**`, callbacks `/api/internal/v1/account-opening/**` та попередні банківські onboarding API не входять до жодної аудиторії gateway. Публікація маршруту не вмикає сам сценарій: Onboarding має `ONBOARDING_OPENING_ENABLED=false` за замовчуванням і потребує окремої конфігурації ключа шифрування й довіреного provider bridge; див. README сервісу Onboarding. За відсутності цієї конфігурації backend повертає 503.

Для наявного спільного стенду зупиніть його Python gateway, який займає порт 18443, та запустіть цей застосунок:

```bash
SPRING_PROFILES_ACTIVE=dev-stack GATEWAY_PORT=18443 \
  java -jar target/obs-api-gateway-0.1.0-SNAPSHOT.jar
```

Профіль використовує `../obs-dev-stack/.local/tls/gateway.crt` і `gateway.key`; перед запуском виконайте `scripts/dev.py init` у стенді. Його CA знаходиться в `../obs-dev-stack/.local/tls/ca.crt`.

Card Management публікує лише перелічені клієнтські endpoints. `/internal/v1/**`, `/bank/v1/**`, `/vault/v1/**` та дочірні `resolve`, `confirm`, `rotate` для stored cards не маршрутизуються. Картковий upstream типово HTTPS; активуйте `upstream-tls` із `GATEWAY_UPSTREAM_TLS_CA`, `GATEWAY_UPSTREAM_TLS_CERTIFICATE` та `GATEWAY_UPSTREAM_TLS_PRIVATE_KEY` для довіри до приватного CA. Gateway workload не потребує машинних карткових allowlists: клієнтські маршрути авторизують Bearer token.

Payroll публікує клієнтські API проєктів за явним переліком дочірніх ресурсів. `/crm/v1/**`, `/internal/v1/**` та банківські маршрути зарплатного сервісу залишаються поза Gateway. Для приватного CA payroll upstream застосовується той самий `upstream-tls`; Bearer токен і multipart документи передаються без зміни path.

## Backoffice

`GATEWAY_AUDIENCE=backoffice` обирає інший набір маршрутів: `/api/auth/**` → `GATEWAY_BACKOFFICE_AUTH_URI` (`http://127.0.0.1:18094`); `/api/admin/employees/**`, `/login`, `/oauth2/authorization/**`, `/login/oauth2/code/**` → той самий Auth; `/api/backoffice/v1/**` → `GATEWAY_BACKOFFICE_URI` (`http://127.0.0.1:18095`). Для Entra налаштуйте у Backoffice Auth redirect URI зовнішнього HTTPS origin. Використовуйте окремий процес і hostname для backoffice: Auth префікс збігається з клієнтським, а browser cookies належать origin. Bank realm API цим gateway не підтримуються.

## Налаштування й інтеграція

- `GATEWAY_MAX_REQUEST_SIZE=12MB` обмежує тіло запиту, включно з chunked. Gateway буферизує вхідне тіло в межах ліміту; відповіді й WebSocket трафік передаються потоково. Великі uploads потребують свідомого збільшення ліміту й розрахунку памʼяті на одночасні запити.
- `GATEWAY_ALLOWED_ORIGINS` — явний список origin через кому для CORS, наприклад `https://localhost:5173`. За замовчуванням список порожній; браузерний клієнт може працювати з тим самим origin. Auth додатково використовує CSRF і SameSite cookies.
- Gateway видаляє вхідні `Forwarded`/`X-Forwarded-*` та формує forwarding headers з безпосереднього socket peer. Довіри до ingress proxy тут немає: якщо перед gateway стоїть балансувальник, він буде визначений як клієнт.
- Поточний клієнтський Auth читає `HttpServletRequest.getRemoteAddr()` і бачить адресу gateway. Реальну IP можна відновити лише після безпечного налаштування довіри до gateway у downstream та обмеження прямого доступу приватною мережею. Backoffice Auth і Backoffice Service мають однаково налаштовувати `BACKOFFICE_TRUSTED_PROXY_CIDRS` на адресу gateway; залишайте в них `server.forward-headers-strategy=none`.
- Auth використовує `__Host-obs-xsrf` на `/` і `__Secure-obs-refresh` на `/api/auth`. Gateway зберігає `Set-Cookie`; frontend отримує CSRF token через `/api/auth/csrf` і передає названий у відповіді header для змінювальних Auth запитів.
- Realtime `/ws` використовує native WebSocket, one-use connection ticket та `Sec-WebSocket-Protocol`. Ticket запитується через `/api/client/v1/realtime/connection-ticket` із Bearer token та `Origin`. WebSocket URI автоматично похідний від realtime HTTP(S) upstream.
- У режимі `jwt` Ticket Service очікує UUID `sub`, audience `obs-ticket-api` та scopes `ticket.client`/`ticket.manager`/`ticket.admin`. Для токенів клієнтського Auth використовуйте `TICKET_AUTHENTICATION_MODE=auth-context` з перевірками Auth і Corporate Access.

Для HTTPS upstream використайте профіль `upstream-tls` та PEM файли `GATEWAY_UPSTREAM_TLS_CA`, `GATEWAY_UPSTREAM_TLS_CERTIFICATE`, `GATEWAY_UPSTREAM_TLS_PRIVATE_KEY`. SSL bundle `gateway-upstream` забезпечує довіру до CA та клієнтський сертифікат для mTLS; перевірка сертифіката сервера залишається ввімкненою. URI потрібного сервісу має починатися з `https://`. Профілі можна поєднати: `SPRING_PROFILES_ACTIVE=tls,upstream-tls`.

## Docker

```bash
docker build -f Dockerfile -t obs-api-gateway ..
docker run --rm --name obs-api-gateway \
  -p 127.0.0.1:8443:8443 \
  -v "$PWD/.local/tls/server.crt:/run/secrets/server.crt:ro" \
  -v "$PWD/.local/tls/server.key:/run/secrets/server.key:ro" \
  -e GATEWAY_TLS_CERTIFICATE=/run/secrets/server.crt \
  -e GATEWAY_TLS_PRIVATE_KEY=/run/secrets/server.key \
  -e GATEWAY_AUTH_URI=http://host.docker.internal:18080 \
  -e GATEWAY_CORPORATE_URI=http://host.docker.internal:18082 \
  -e GATEWAY_PROFILE_URI=http://host.docker.internal:18083 \
  obs-api-gateway
```

Контекст збірки охоплює Gateway та `obs-tls` у батьківському каталозі `banking`. Контейнер працює під непривілейованим UID 10001 на Temurin 25.0.5.1. Основний listener у контейнері слухає `0.0.0.0`; management залишається на loopback. Для зовнішнього health probe окремо задайте `GATEWAY_MANAGEMENT_ADDRESS=0.0.0.0` та відкрийте порт 9088 лише потрібній мережі. У Docker `127.0.0.1` upstream означає сам контейнер: використовуйте DNS сервісів у приватній Docker мережі або `host.docker.internal` у Docker Desktop. Контейнер запускає профіль `tls`. Надайте UID 10001 право читати тільки змонтовані серверні матеріали. Закритий ключ CA залишайте поза контейнером.

Кредитний API `/api/v1/loans/**` маршрутизується лише у client audience до `GATEWAY_LOAN_URI` (HTTPS, стандартно localhost:18098). Внутрішні loan-offers/loan-agreements/documents не публікуються.
