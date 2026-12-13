# 0003. 서킷브레이커에 Resilience4j를 직접 사용
## 배경
- 모델 서버(FastAPI) 장애가 장비 데이터 수신을 막지 않아야 한다(설계 원칙 3). 모델 서버 호출에 서킷브레이커·재시도·타임아웃이 필요하다.
- Spring Boot 4에서 Resilience4j를 쓰는 방법은 두 가지다.
  1. Resilience4j를 직접 쓴다.
  2. Spring Cloud CircuitBreaker 추상화를 거쳐 쓴다.

## 결정
- `io.github.resilience4j:resilience4j-spring-boot4`(2.4.0)를 직접 사용한다.

## 검토한 대안
**Spring Cloud CircuitBreaker (`spring-cloud-starter-circuitbreaker-resilience4j`)**
- 장점: `CircuitBreakerFactory` 인터페이스 뒤에 구현체를 숨겨, 구현체를 바꿔도 호출 코드가 바뀌지 않는다.
- 채택하지 않은 이유:
  - 구현체를 바꿀 계획이 없어 추상화의 이점이 없다.
  - 이 프로젝트는 Spring Cloud를 다른 곳에 쓰지 않는다. 서킷브레이커 하나 때문에 Spring Cloud BOM과 Commons가 들어오고, Boot 버전과 Spring Cloud 릴리스의 호환을 따로 관리해야 한다.

Spring Cloud(Gateway, OpenFeign 등)를 이미 쓰는 환경이었다면 추상화를 택했을 것이다.

## 결과
- 서킷브레이커·재시도·타임아웃 설정을 `resilience4j.*` 설정으로 직접 다룬다.
- Spring Boot BOM이 관리하지 않는 라이브러리라 버전(2.4.0)을 `build.gradle`에 직접 적고 관리한다.
- 모델 서버 클라이언트는 `@CircuitBreaker` 어노테이션으로 장애 대응 코드를 분리한다. AOP(`spring-boot-starter-aspectj`)가 필요하고, 같은 클래스 안 호출에는 적용되지 않아 서킷이 실제로 열리는지 테스트로 확인한다.
