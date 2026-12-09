# 0003. 서킷브레이커에 Resilience4j를 직접 사용
- 상태: 채택
- 날짜: 2026-12-07

## 배경
모델 서버(FastAPI) 장애가 장비 데이터 수신을 막지 않아야 한다(설계 원칙 3). 모델 서버 호출에 서킷브레이커·재시도·타임아웃이 필요하다.
Spring Boot 4에서 Resilience4j를 쓰는 방법은 두 가지다. Resilience4j를 직접 쓰거나, Spring Cloud CircuitBreaker 추상화를 거쳐 쓰는 것이다. 어느 쪽이든 실제 동작은 Resilience4j가 한다.

## 결정
`io.github.resilience4j:resilience4j-spring-boot4`(2.4.0)를 직접 사용한다.

## 검토한 대안
**Spring Cloud CircuitBreaker (`spring-cloud-starter-circuitbreaker-resilience4j`)**
- 장점: `CircuitBreakerFactory` 인터페이스 뒤에 구현체를 숨겨, 구현체를 바꿔도 호출 코드가 바뀌지 않는다. OpenFeign과 쉽게 통합된다.
- 채택하지 않은 이유:
  - 구현체를 바꿀 계획이 없어 추상화의 이점이 없다.
  - 이 프로젝트는 Spring Cloud를 다른 곳에 쓰지 않는다. 서킷브레이커 하나 때문에 Spring Cloud BOM과 Commons가 들어오고, Boot 버전과 Spring Cloud 릴리스의 호환을 따로 관리해야 한다.
  - 실제로 추가했을 때 쓰지 않는 디스커버리 클라이언트가 `/actuator/health`에 `discoveryComposite: UNKNOWN`으로 나타났다.
  - 공통 인터페이스라 Resilience4j 고유 기능(어노테이션 조합, `resilience4j.*` 설정)을 쓰기가 덜 자연스럽다.

Spring Cloud(Gateway, OpenFeign 등)를 이미 쓰는 환경이었다면 추상화를 택했을 것이다.

## 결과
- 서킷브레이커·재시도·타임아웃 설정을 `resilience4j.*` 설정으로 직접 다룬다.
- Spring Boot BOM이 관리하지 않는 라이브러리라 버전(2.4.0)을 `build.gradle`에 직접 적고 관리한다.
- 어노테이션(`@CircuitBreaker` 등)을 쓰려면 AOP(`spring-boot-starter-aspectj`)가 필요하다. 모델 서버 클라이언트에서는 어노테이션(`@CircuitBreaker`) 방식을 쓰고 `spring-boot-starter-aspectj`를 추가한다. 비즈니스 코드와 장애 대응 코드를 분리하는 선언적 방식을 택했다. 대신 AOP 프록시라서 같은 클래스 안에서 호출하면 적용되지 않으므로(self-invocation), 서킷이 실제로 열리는지를 테스트로 검증한다. (2026-12-08 추가)
- 재시도는 Spring Framework 7 기본 기능과 비교한 뒤 정한다(CLAUDE.md 기술 스택 참고).
