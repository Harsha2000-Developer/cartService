# cartservice

Shopping cart service for the ecommerce platform. A signed-in user keeps one cart of products and
quantities. Every change is published on `carts.v1`, which is how checkout in orders learns what
to sell, and the cart empties itself when its order is confirmed. It never calls another service.

| | |
| --- | --- |
| Language / framework | Java 21, Spring Boot 4.2 (virtual threads) |
| Storage | PostgreSQL 17, schema managed by Flyway |
| Messaging | Kafka: idempotent consumers, dead-letter topics, transactional outbox |
| Security | OAuth2 resource server, JWT bearer tokens |
| Ports | 9004 API, 9104 management locally; 8080 and 8081 in containers |

## In plain words

This service keeps each customer's **shopping cart**: which products, and how many of each.

- A signed-in customer adds, changes and removes items in their own cart.
- It keeps small copies of users (`UserCopy`, from `users.v1`) and products (`ProductCopy`,
  from `products.v1`), so it can show names and prices without calling other services.
- Every change to a cart is announced on `carts.v1`. The order service listens, so at checkout it
  knows exactly what is in the cart.
- When an order is confirmed (`OrderConfirmed` on `orders.v1`), the cart empties itself.

**A typical request, step by step** (`PUT /api/v1/carts/{userId}/items/{productId}`):

1. `CartController` receives the request and checks the caller may change this cart.
2. `CartService.setItemQuantity` checks the user has a profile and the product is on sale, updates
   the `Cart` and saves it through `CartRepository`.
3. It asks `EventPublisher` to announce `CartChanged` with the whole cart.
4. The controller returns the cart as a `CartResponse`. `OutboxToKafkaSender` sends the event.

## How the code is organised

The code is split into layers. Each layer has one job, and a request always passes through them
in the same order:

```
 HTTP request ──▶ controller ──▶ service ──▶ repository ──▶ database
                     │             │
                    dto          model          event/outgoing ──▶ Kafka (tells other services)
                                   ▲
 Kafka ─────────▶ event/incoming ──┘           (hears from other services)
```

| Folder (package) | What it holds | In this service |
| --- | --- | --- |
| `controller` | HTTP endpoints. Reads the request, calls a service, returns the response. | `ApiPaths`, `CartController` |
| `dto` | Request and response objects (the JSON shapes of the API). | `CartItemRequest`, `CartResponse` |
| `service` | Business rules. Decides what is allowed and what happens. | `CartService`, `UserAndProductCopyService` |
| `model` | Database tables as Java classes (JPA entities) and simple value types. | `Cart`, `CartView`, `OutboxMessage`, `ProcessedEvent`, `ProductCopy`, `UserCopy` |
| `repository` | Database access. Spring Data writes the SQL for us. | `CartRepository`, `OutboxRepository`, `ProcessedEventRepository`, `ProductCopyRepository`, `UserCopyRepository` |
| `event/incoming` | Kafka listeners that react to other services' events. | `BadEventException`, `CartEventListeners`, `DuplicateEventFilter`, `IncomingEvent`, `IncomingEventPayloads`, `IncomingEventReader` |
| `event/outgoing` | Events this service sends to Kafka, and the outbox that sends them. | `CartEvents`, `EventPublisher`, `OutboxToKafkaSender` |
| `event` | Things shared by incoming and outgoing events (topic names, message wrapper). | `EventEnvelope`, `KafkaTopics` |
| `exception` | Error types and the handler that turns them into JSON error responses. | `ApiExceptionHandler`, `BusinessException`, `ConflictException`, `NotFoundException` |
| `security` | Login check (JWT tokens from Keycloak) and roles. | `CurrentUser`, `KeycloakRoleConverter`, `SecurityConfig`, `SecurityErrorHandler` |
| `config` | Settings and Spring setup. | `AppProperties`, `ClockConfig`, `KafkaConsumerConfig`, `KafkaTopicConfig`, `OpenApiConfig` |

Shared rules for all layers, checked by `ArchitectureTest` on every build:

- A controller never touches the database or Kafka directly. It always goes through a service.
- Only services and event classes use repositories.
- Models, services and repositories know nothing about HTTP.

**Tools used in the code**

- **DTOs** (Data Transfer Objects) in `dto` are the exact shape of JSON going in and out of the
  API. They are kept separate from the database models in `model`, so the database can change
  without breaking API clients, and clients can never set fields they should not (like `id`).
- **Lombok** writes repetitive Java for us at compile time: `@Getter` creates getter methods,
  `@RequiredArgsConstructor` creates the constructor that Spring uses to inject dependencies,
  `@NoArgsConstructor` creates the empty constructor JPA needs, and `@Slf4j` creates the `log`
  object. Your IDE needs the Lombok plugin (IntelliJ has it built in; for VS Code install
  "Language Support for Java" which includes it).
- **JPA / Hibernate (ORM)** maps each class in `model` marked `@Entity` to a database table, and
  each interface in `repository` gets its queries generated by Spring Data from the method name,
  for example `findByActiveTrue`. Table changes are written as SQL files in
  `src/main/resources/db/migration` and applied by Flyway at startup.
- **SLF4J logging**: every service class logs what it does with `log.info(...)` (normal business
  events such as "Created product ..."), `log.warn(...)` (something unusual but handled) and
  `log.debug(...)` (detail for troubleshooting). With the `local` profile the `com.ecommerce`
  packages log at DEBUG level.

## Words you will see

| Word | Meaning |
| --- | --- |
| Event | A short message saying "this happened", such as `ProductUpdated`. Sent through Kafka so other services can react. |
| Command | A message asking another service to do something, such as `ReserveStock`. The answer comes back as an event. |
| Kafka topic | A named channel for messages, such as `products.v1`. Services publish to it and listen to it. |
| Outbox | A table (`outbox_messages`) where an event is saved in the same database transaction as the change it describes. `OutboxToKafkaSender` then sends it to Kafka every half second. This way an event is never lost and never sent for a change that was rolled back. |
| Duplicate filter | Kafka can deliver the same message twice. `DuplicateEventFilter` remembers handled event IDs in `processed_events` and skips repeats. |
| Copy (`ProductCopy`, `UserCopy`, `CartCopy`) | This service's own small copy of another service's data, kept up to date from that service's events, so it never has to call the other service. |
| Dead-letter topic (`.dlt`) | Where a message goes when it can never be processed (for example broken JSON), so it does not block the messages behind it. |
| Revision / version | A counter that goes up on every change. Used to ignore old messages that arrive late, and to stop two people overwriting each other's changes. |

## Design details (for developers)

```
 users.v1 ────┐
 products.v1 ─┼─▶ event/incoming ──▶ UserAndProductCopyService ──▶ known_users, known_products
 orders.v1 ───┘        │
                       └──────▶ CartService.emptyCartAfterOrder
 HTTPS + JWT ──▶ controller ──▶ CartService ──▶ carts, cart_items ──▶ outbox ──▶ carts.v1
```


**Local copies instead of calls.** The cart knows which users have a profile from `users.v1` and
product names, prices and availability from `products.v1`. A user without a profile gets 409
`USER_NOT_REGISTERED`; an unknown product 404; a deactivated one 409 `PRODUCT_INACTIVE`. Product
snapshots older than the stored revision are ignored. Prices shown are indicative: orders prices
the order again from its own catalog copy.

**Revisions.** The cart's `revision` goes up with every change and is published with each
snapshot. Checkout records the revision it bought; `OrderConfirmed` empties the cart only if it
still has that revision, so items added while checkout ran are kept.

**Limits.** At most 50 different products, 1 to 100 of each. Changes to one cart are serialized
with a row lock.

## API

All routes need `Authorization: Bearer <JWT>` with audience `ecommerce-api`. A customer may use
only their own user ID; `admin` may use any. Swagger UI: `http://localhost:9004/swagger-ui.html`.

| Method and path | Result |
| --- | --- |
| `GET /api/v1/carts/me` | 200, the caller's cart (empty if never used) |
| `GET /api/v1/carts/{userId}` | 200, that cart |
| `PUT /api/v1/carts/{userId}/items/{productId}` | 200 with the cart; body `{"quantity": 2}` |
| `DELETE /api/v1/carts/{userId}/items/{productId}` | 200 with the cart; removing a missing item is a no-op |
| `DELETE /api/v1/carts/{userId}` | 204, cart emptied |

```json
{
  "userId": "6f1d3a52-...",
  "revision": 3,
  "items": [
    { "productId": "1cee...", "name": "Desk Lamp", "unitPrice": 24.99, "quantity": 2,
      "lineTotal": 49.98, "available": true }
  ],
  "total": 49.98,
  "updatedAt": "2026-12-06T03:40:00Z"
}
```

Error codes: `VALIDATION_FAILED`, `MALFORMED_BODY`, `INVALID_PARAMETER`, `UNAUTHENTICATED`,
`ACCESS_DENIED`, `PRODUCT_NOT_FOUND`, `USER_NOT_REGISTERED`, `PRODUCT_INACTIVE`, `CART_FULL`,
`CONCURRENT_UPDATE`, `RESOURCE_BUSY`, `INTERNAL_ERROR`.

## Messages

**Consumed**

| Topic | Types | Effect |
| --- | --- | --- |
| `users.v1` | `UserRegistered`, `UserUpdated` | Records the user and their name |
| `products.v1` | `ProductCreated`, `ProductUpdated` | Updates name, price, active (newest revision wins) |
| `orders.v1` | `OrderConfirmed` `{orderId, customerId, cartRevision}` | Empties the cart if still at that revision |

**Published** on `carts.v1`, key = user ID:

| Type | Data |
| --- | --- |
| `com.ecommerce.carts.CartChanged` | `{userId, revision, items: [{productId, quantity}]}`, the whole cart |

Failing messages are retried with backoff; invalid ones go to `<topic>.cartservice.dlt`.

## Configuration

| Variable | Default | Purpose |
| --- | --- | --- |
| `SPRING_PROFILES_ACTIVE` | none | `local`, `dev`, `staging` or `prod` |
| `PORT` / `MANAGEMENT_PORT` | 9004 / 9104 | API and actuator ports |
| `DATABASE_URL` | `jdbc:postgresql://localhost:5432/carts` | JDBC URL |
| `DATABASE_USERNAME` / `DATABASE_PASSWORD` | `carts` / empty | Database credentials (from Secrets Manager in AWS) |
| `DATABASE_POOL_SIZE` | 10 | Hikari pool size |
| `KAFKA_BOOTSTRAP_SERVERS` | `localhost:9092` | Kafka brokers |
| `OAUTH2_ISSUER_URI` | `http://localhost:8180/realms/ecommerce` | Token issuer |
| `OAUTH2_AUDIENCE` | `ecommerce-api` | Required `aud` claim |
| `KAFKA_LISTENER_CONCURRENCY` | 3 | Consumer threads per listener |
| `TRACING_SAMPLING_PROBABILITY` | 0.1 (1.0 local and dev) | Share of requests traced |
| `MANAGEMENT_OPENTELEMETRY_TRACING_EXPORT_OTLP_ENDPOINT` | unset | OTLP traces endpoint |

`app.*` settings (outbox interval, batch size, topic creation) are bound to the validated
`AppProperties` record, so a bad value stops startup. Profiles:

| Profile | Used by | Differences |
| --- | --- | --- |
| `local` | developers, Docker Compose | Creates topics, plain logs, full tracing |
| `test` | integration tests | Testcontainers Postgres and Kafka |
| `dev`, `staging`, `prod` | EKS | MSK over IAM, JSON (ECS) logs, Swagger off in prod |

## How to run

### Tests

```bash
mvn verify
```

Runs unit tests, MVC slice tests, ArchUnit rules and integration tests against real Postgres and
Kafka in Docker (Testcontainers). Without Docker the integration tests are skipped. CI enforces
80% line coverage; the JaCoCo report is in `target/site/jacoco/index.html`.

### Locally with the platform stack

The [ecommerce-platform](../ecommerce-platform) repo starts Postgres, Kafka, Keycloak and all
services with Docker Compose:

```bash
cd ../ecommerce-platform
docker compose up -d
```

To run only this service from your IDE against that stack:

```bash
docker compose -f ../ecommerce-platform/compose.yaml up -d postgres kafka keycloak
SPRING_PROFILES_ACTIVE=local mvn spring-boot:run
```

Get a token for the test user `alice` (password `alice`), who needs a profile in usermanagement first, and add a product:

```bash
TOKEN=$(curl -s -d grant_type=password -d client_id=ecommerce-cli -d username=alice -d password=alice \
  http://localhost:8180/realms/ecommerce/protocol/openid-connect/token | jq -r .access_token)
ALICE=6f1d3a52-7b8e-4c2a-9d1f-1a2b3c4d5e01   # alice's fixed ID in the local realm
curl -s -X PUT localhost:9004/api/v1/carts/$ALICE/items/<product-id> -H "Authorization: Bearer $TOKEN" \
  -H 'Content-Type: application/json' -d '{"quantity":2}'
```

### Docker image

```bash
docker build -t ecommerce/cartservice:dev .
```

Multi-stage build on Eclipse Temurin 21; runs as a non-root user with Spring Boot's layered jar.

### Kubernetes

The Helm chart is in `deploy/helm/cartservice` with values per environment:

```bash
helm upgrade --install cartservice deploy/helm/cartservice -n ecommerce \
  -f deploy/helm/cartservice/values-dev.yaml \
  --set image.tag=<git-sha> \
  --set config.DATABASE_URL=<terraform output database_jdbc_url> \
  --set externalSecret.remoteKey=<terraform output database_secret_arn> \
  --set config.KAFKA_BOOTSTRAP_SERVERS=<platform output msk_bootstrap_brokers_iam> \
  --set config.OAUTH2_ISSUER_URI=<issuer>
```

It deploys the service with probes, resource limits, a read-only root file system, an HPA, a
PodDisruptionBudget, a NetworkPolicy, a ServiceMonitor for Prometheus, an ALB Ingress for
`/api/v1/carts`, and an ExternalSecret that copies the database credentials from Secrets Manager.
CI normally does this; see below.

### AWS infrastructure (Terraform)

`infra/terraform` creates what this service owns. Shared infrastructure (VPC, EKS, MSK, ingress
controller, External Secrets) comes from `ecommerce-platform`.

| Stack | Creates |
| --- | --- |
| `envs/shared` | ECR repository (immutable tags, scan on push) |
| `envs/dev`, `staging`, `prod` | RDS Postgres 17 (encrypted, SSL only, managed password, Multi-AZ in prod), `carts.v1` topic, dead-letter topics, IAM role (read `users.v1`, `products.v1`, `orders.v1`) for the pods bound with EKS Pod Identity |

```bash
cp infra/terraform/envs/backend.hcl.example infra/terraform/envs/backend.hcl   # fill in the bucket
cd infra/terraform/envs/dev
terraform init -backend-config=../backend.hcl
terraform plan -var state_bucket=<bucket>
```

## CI/CD

`.github/workflows/ci.yml` calls the shared pipeline in `ecommerce-platform`: build and test,
CodeQL, dependency and image scans, Helm lint, Terraform checks and plan on pull requests; on
`main` it pushes the image to ECR and deploys to dev, then to staging and prod after approval in
GitHub environments.
