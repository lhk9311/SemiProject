# SISEON — 안경 판매 쇼핑몰

> **프레임워크 없이 Servlet/JSP로 직접 구현한 MVC(Model2) E-Commerce 플랫폼**
> Spring이 대신 해주는 일(프론트 컨트롤러, 뷰 이동, 커넥션 풀, 필터)을 직접 만들면서
> 웹 요청이 어떻게 처리되는지 이해하는 것을 목표로 한 4인 팀 프로젝트입니다.

<br>

## 프로젝트 개요

| 항목 | 내용 |
|---|---|
| 진행 기간 | 2025.11.28 ~ 2025.12.26 (4주) |
| 팀 구성 | 4인 팀 프로젝트 |
| 아키텍처 | MVC Model2 + Front Controller 패턴 (프레임워크 미사용, 직접 구현) |
| Backend | Java 17, Servlet 6 (Jakarta EE), JSP, JSTL/EL |
| Server | Apache Tomcat 10.1 |
| Database | Oracle, JDBC (Tomcat JNDI DataSource 커넥션 풀) |
| Frontend | HTML, CSS, JavaScript, jQuery, Bootstrap |
| 외부 API | Naver/Kakao OAuth2, CoolSMS, Chart.js |
| 보안 | SHA-256 (비밀번호), AES-256 (이메일·전화번호), Gmail SMTP (OTP) |

<br>

## 링크

- **PPT (코드 설명 / 스토리보드 / 다이어그램)**: [Canva 바로가기](https://www.canva.com/design/DAHBM_4bkgg/9G5BpjgAa5WxccCtyKX6eA/edit)
- **시연 영상**: [YouTube 바로가기](https://www.youtube.com/watch?v=UBd21oA-Vpc)
- **블로그**
  - [배포 정리: JSP/Servlet + Tomcat + Oracle XE(Docker) Vultr](https://lhk9311.tistory.com/6)
  - [OAuth 2.0 소셜 로그인 흐름 분석 (네이버)](https://lhk9311.tistory.com/18)

## 로컬 실행

1. Eclipse에서 Dynamic Web Project로 import, 서버는 Tomcat 10.1
2. Tomcat `context.xml`에 JNDI DataSource(`SemiProject`) 등록 → [배포 문서 9번](./docs/deploy-vultr.md#9-tomcat-contextxml-db-연결-설정) 참고
3. `SemiProject/src/main/java/secret.properties.example`을 같은 폴더에 `secret.properties`로 복사하고 값 입력
   - API 키, Gmail 앱 비밀번호, AES 키 등 민감한 값은 이 파일에서만 관리하며 `.gitignore`로 커밋에서 제외됩니다.
   - 코드에서는 `AppConfig.get("naver.client-id")`처럼 읽습니다 (`sp/util/config/AppConfig.java`).

## 상세 문서

| 문서 | 내용 |
|---|---|
| [배포 과정 정리](./docs/deploy-vultr.md) | Vultr + Tomcat + Oracle XE(Docker) + Nginx + HTTPS 배포 전 과정, Context Path로 인한 OAuth 콜백 실패 트러블슈팅, 보안 보완점 |
| [OAuth 2.0 소셜 로그인 흐름](./docs/oauth-social-login.md) | 네이버/카카오 로그인을 요청 단위로 분석 (state 검증, code → token 교환, 회원 분기), Spring Security OAuth2와 비교 |

<br>

## 요청 처리 흐름

모든 요청(`*.sp`)은 서블릿 하나(`FrontController`)로 들어오고,
URI에 매핑된 컨트롤러가 일을 처리한 뒤 JSP로 forward 하거나 다른 URL로 redirect 합니다.

```mermaid
flowchart LR
    B[Browser] -->|"/login.sp"| F[RememberMeFilter]
    F --> FC["FrontController<br/>@WebServlet(*.sp)"]
    FC -->|"Command.properties<br/>URI → 클래스"| C["LoginController<br/>extends AbstractController"]
    C --> D["MemberDAO_imple"]
    D -->|"JNDI DataSource<br/>(커넥션 풀)"| DB[(Oracle)]
    C -->|"isRedirect = false"| J["/WEB-INF/*.jsp<br/>forward"]
    C -->|"isRedirect = true"| R["sendRedirect<br/>새 URL로 재요청"]
```

| 계층 | 역할 | 해당 코드 |
|---|---|---|
| Front Controller | 모든 `*.sp` 요청을 받는 유일한 서블릿. URI로 컨트롤러를 찾아 실행 | `sp/common/controller/FrontController.java` |
| URL 매핑 | URI → 컨트롤러 클래스명 (128개 매핑) | `WEB-INF/Command.properties` |
| Controller | 파라미터 처리, 세션 확인, DAO 호출, 이동할 뷰 결정 | `AbstractController`를 상속한 `*Controller` |
| Model | SQL 실행, DTO 매핑 | `*DAO` 인터페이스 + `*DAO_imple` 구현체, `*DTO` |
| View | request에 담긴 데이터를 JSTL/EL로 렌더링 | `WEB-INF/**/*.jsp` |

Spring MVC에 대응시키면 `FrontController` = `DispatcherServlet`, `Command.properties` = `@RequestMapping`,
`setViewPage()` = 컨트롤러의 `return "뷰이름"` 입니다.

<br>

## Servlet/JSP 구현 포인트

### 1. Front Controller — 진입점이 서블릿 하나

```java
@WebServlet(urlPatterns = { "*.sp" })
public class FrontController extends HttpServlet {

    // URI → 컨트롤러 클래스 (init()에서 1번만 채우고 이후엔 읽기만 함)
    private final Map<String, Class<? extends AbstractController>> cmdMap = new HashMap<>();
```

```properties
# WEB-INF/Command.properties
/login.sp=hk.login.controller.LoginController
/shop/orderList.sp=hk.member.controller.OrderListController
/admin/claimComplete.sp=hk.admin.controller.AdminClaimCompleteController
```

새 기능을 추가할 때 서블릿을 만들지 않고, 컨트롤러 클래스를 만들어 properties에 한 줄 추가합니다.
공통 처리(예외 시 에러 페이지, 매핑 없는 URI는 404)는 FrontController 한 곳에서 합니다.

### 2. 서블릿 생명주기와 스레드 — init()은 한 번, 요청은 스레드별로

```
서버 기동 후 첫 요청 → init()        : Command.properties 읽기, 클래스 로딩 (1회)
매 요청            → service()       : doGet()/doPost() → 컨트롤러 실행 (요청마다, 스레드별)
서버 종료          → destroy()
```

Tomcat은 서블릿 인스턴스를 **하나만** 만들고, 동시에 들어온 요청을 **여러 스레드**가 그 인스턴스로 처리합니다.
그래서 서블릿(과 서블릿이 들고 있는 객체)에 요청별 상태를 필드로 두면 안 됩니다.
이 프로젝트에서 실제로 이 문제가 있었고, 아래 트러블슈팅 03에서 고쳤습니다.

```java
// 요청마다 컨트롤러를 새로 생성 → viewPage, isRedirect, DAO 가 이 요청 전용이 됨
AbstractController action = cls.getDeclaredConstructor().newInstance();
action.execute(request, response);
```

### 3. forward vs redirect, 그리고 스코프

컨트롤러는 `setRedirect()`와 `setViewPage()`로 이동 방식만 정하고, 실제 이동은 FrontController가 합니다.

```java
if (action.isRedirect()) {
    response.sendRedirect(viewPage);              // 브라우저가 새 URL로 다시 요청
} else {
    request.getRequestDispatcher(viewPage)
           .forward(request, response);           // 서버 안에서 JSP로 넘김 (같은 request)
}
```

| | forward | redirect |
|---|---|---|
| 요청 수 | 1번 (서버 내부 이동) | 2번 (브라우저가 재요청) |
| 주소창 | `orderList.sp` 그대로 | 새 URL로 바뀜 |
| request 스코프 데이터 | 유지됨 | **사라짐** |
| 사용한 곳 | 목록/상세 조회 → JSP 렌더링 | 로그인 성공, 클레임 처리 같은 상태 변경 후 |

**조회 → forward + request 스코프** (`OrderListController`)

```java
List<OrderDTO> orderList = odao.selectMyOrderList(userid, status, startDate, endDate, startRow, endRow);
request.setAttribute("orderList", orderList);     // 이번 요청에서만 쓰는 데이터
super.setRedirect(false);
super.setViewPage("/WEB-INF/hk_member/orderlist.jsp");
```

```jsp
<c:forEach var="o" items="${orderList}" varStatus="st"> ... </c:forEach>
```

**상태 변경 → redirect + session 스코프 1회성 메시지** (`AdminClaimCompleteController` → `claimList.jsp`)

redirect 하면 request가 새로 만들어져서 request에 담은 메시지가 사라집니다.
그래서 메시지는 session에 담고, 화면에서 한 번 보여준 뒤 바로 지웁니다 (Post/Redirect/Get).
새로고침해도 처리완료가 다시 실행되지 않습니다.

```java
session.setAttribute("alertMsg", "클레임이 처리완료되었습니다.");
super.setRedirect(true);
super.setViewPage(request.getContextPath() + "/admin/claimList.sp");
```

```jsp
<c:if test="${not empty sessionScope.alertMsg}">
    <script>alert("${sessionScope.alertMsg}");</script>
    <c:remove var="alertMsg" scope="session"/>
</c:if>
```

| 스코프 | 수명 | 이 프로젝트에서 담은 것 |
|---|---|---|
| request | 요청 1번 | 조회 결과 목록, 페이징 정보, `msg.jsp`에 넘길 메시지 |
| session | 브라우저별, 로그아웃/만료까지 | `loginuser`(로그인 회원), `alertMsg`, 비밀번호 재설정 권한 |
| application | 서버 실행 동안 전체 공유 | `ServletContext` — 매핑 파일·업로드 경로 계산(`getRealPath`) |

세션은 Tomcat 메모리에 저장되므로 서버를 재시작하면 로그인이 풀립니다.
서버를 여러 대로 늘리면 세션 공유(세션 클러스터링, Redis 등)가 필요합니다.

### 4. Filter — 컨트롤러 앞에서 공통 처리

`RememberMeFilter`는 모든 컨트롤러보다 먼저 실행되어, 세션이 없을 때 `rememberMe` 쿠키 토큰으로
회원을 조회해 세션에 `loginuser`를 넣어줍니다. 컨트롤러마다 자동 로그인 코드를 넣지 않아도 됩니다.

```
로그인(자동 로그인 체크) → UUID 토큰 DB 저장 + HttpOnly 쿠키(7일) 발급
다음 방문 → RememberMeFilter → 쿠키 토큰으로 회원 조회 → session.setAttribute("loginuser")
로그아웃 → 토큰 DB 삭제 + 쿠키 만료
```

필터도 서블릿처럼 컨테이너가 인스턴스를 하나만 만들어 모든 요청이 공유하므로, DAO는 필드가 아니라 `doFilter()` 안에서 생성합니다.

### 5. JSP — WEB-INF 아래에 두고, 결국 서블릿으로 변환됨

- JSP 80개를 전부 `/WEB-INF/` 아래에 두었습니다. WEB-INF는 브라우저가 URL로 직접 열 수 없어서,
  화면은 반드시 `*.sp` → 컨트롤러 → forward 경로로만 보입니다. 컨트롤러를 거치지 않고 JSP를 여는 것을 막는 장치입니다.
- JSP는 첫 요청 때 Tomcat이 서블릿 코드(`orderlist_jsp.java`)로 변환·컴파일해서 실행합니다.
  HTML은 `out.write(...)`로, `<c:forEach>`는 반복문으로 바뀝니다. 그래서 첫 요청이 느리고, JSP 문법 오류는 컴파일 오류로 나타납니다.
- 화면 로직은 스크립틀릿(`<% %>`) 대신 JSTL/EL(`${orderList}`)로 작성하고, 공통 영역은 `<jsp:include page="header.jsp"/>`로 분리했습니다.

### 6. DataSource — 커넥션 풀을 컨테이너가 관리

```java
Context envContext = (Context) new InitialContext().lookup("java:/comp/env");
ds = (DataSource) envContext.lookup("SemiProject");   // context.xml 에 정의된 커넥션 풀
conn = ds.getConnection();                            // 풀에서 빌려오고, close() 하면 반납
```

DB 접속 정보는 코드가 아니라 Tomcat `context.xml`에 두고, 커넥션 생성·재사용은 Tomcat이 관리합니다.
`close()`는 연결을 끊는 게 아니라 풀에 돌려주는 동작입니다.

<br>

## 대표 기능 흐름

### 로그인

```mermaid
sequenceDiagram
    participant B as Browser
    participant FC as FrontController
    participant C as LoginController
    participant D as MemberDAO
    B->>FC: POST /login.sp
    FC->>C: new LoginController().execute()
    C->>D: login(userid, SHA-256(passwd))
    D-->>C: MemberDTO
    alt 실패 / 탈퇴 회원
        C-->>FC: forward /WEB-INF/msg.jsp (message, loc)
    else 휴면 회원
        C-->>FC: forward /WEB-INF/hk_login/idleAccount.jsp
    else 성공
        C->>C: session.setAttribute("loginuser")
        C->>D: saveRememberMeToken() (자동 로그인 체크 시)
        C-->>FC: redirect /admin.sp 또는 /mypage.sp
    end
    FC-->>B: 응답
```

같은 `/login.sp`에서 GET이면 로그인 화면, POST면 로그인 처리로 나눴습니다 (`request.getMethod()`).

### 클레임 처리 (취소/교환/반품)

```mermaid
stateDiagram-v2
    [*] --> REQUEST: 사용자 신청 (주문상품 단위)
    REQUEST --> APPROVED: 관리자 승인 (처리대기)
    REQUEST --> REJECTED: 관리자 반려 (사유 입력)
    APPROVED --> COMPLETED: 관리자 처리완료
    note right of COMPLETED
        하나의 트랜잭션
        1. 주문상세 COMPLETED + 배송취소
        2. 주문 결제취소
        3. 상품 재고 복구
    end note
```

<br>

## 담당 역할 (My Contribution)

### 회원 인증 도메인

| 기능 | 구현 내용 |
|---|---|
| 회원가입 | AJAX 아이디 중복 검사 + 트랜잭션 기반 회원/배송지 테이블 동시 INSERT |
| 로그인 / 로그아웃 | HttpSession 기반 인증 상태 유지, 관리자/일반 회원 분기 처리 |
| 자동 로그인 | UUID 토큰 + HttpOnly 쿠키 + Filter 기반 세션 복원 |
| 소셜 로그인 | Naver/Kakao OAuth2 — 기존 회원 자동 로그인, 신규 회원 추가 정보 입력 플로우 |
| 아이디 저장 | Session(서버 인증)과 localStorage(클라이언트 상태) 역할 분리 |
| 비밀번호 찾기 | Gmail SMTP 인증코드 발송 → 세션 기반 재설정 권한 부여 → SHA-256 암호화 저장 |
| 휴면 계정 해제 | 로그인 시 idle 값 확인 → idle=0 UPDATE → 재로그인 유도 |
| 아이디 찾기 / 회원탈퇴 | name·email 조회 + session.invalidate() 기반 로그아웃 처리 |

### 마이페이지 — 주문 / 클레임

| 기능 | 구현 내용 |
|---|---|
| 주문 목록 조회 | 상태(status) 필터 + 기간(range) 파라미터 서버 계산 + 페이징 처리 + JSTL 렌더링 |
| 주문 상세 조회 | `tbl_order`, `tbl_order_detail`, `tbl_product` JOIN 조회 + OrderDetailDTO 매핑 |
| 클레임 신청 | 주문상품(odrdetailno) 단위 취소/교환/환불 팝업 (window.open) + radio 버튼 유효성 검사 |

### 백오피스 — 관리자 기능

| 기능 | 구현 내용 |
|---|---|
| 클레임 관리 | REQUEST → APPROVED(처리대기) → COMPLETED(처리완료) 3단계 상태 흐름 설계 |
| 클레임 반려 | 반려 사유 입력 폼 → REJECTED 상태 업데이트 + 사용자 화면 모달 반영 |
| 회원 목록 / 검색 | 페이징(startRno~endRno) + searchType/searchWord 파라미터 기반 동적 쿼리 |
| 회원 상세 조회 | tbl_member + tbl_grade JOIN 조회 → 상세 정보 렌더링 |
| 문자 발송 | CoolSMS API + AJAX 비동기 전송 → JSON 응답 처리 |
| 일괄 휴면 해제 | 체크박스 선택 → userid 배열 서버 전달 → idle 일괄 UPDATE |
| 블랙리스트 관리 | admin_memo 200자 서버사이드 컷(Validation) + 키워드 감지 아이콘 표시 |
| 관리자 대시보드 | DB `COUNT(*)` 집계 + Chart.js 최근 7일 가입 추이 라인 차트 시각화 |

### 공통

| 기능 | 구현 내용 |
|---|---|
| Front Controller 개선 | 컨트롤러 공유 인스턴스 → 요청별 인스턴스로 변경 (스레드 안전성), 404/에러 페이지 공통 처리 |

<br>

## 트러블슈팅

### 01. 주문 이력 데이터 보존 — 배송지 스냅샷 적용

**문제**
배송지 FK 참조 구조에서 회원이 주소를 변경하면, 이미 완료된 과거 주문의 배송지 정보까지 함께 변경되는 문제 발생.

**원인**
주문 상세 화면에서 배송지를 `tbl_member`의 주소 컬럼을 직접 참조하는 구조였기 때문. 주문 시점의 데이터가 아닌 현재 회원 정보가 출력됨.

**해결**
주문 테이블(`tbl_order_detail`)에 배송지 컬럼 (`postcode`, `address`, `detailaddress`, `extraaddress`)을 추가하고, 주문 INSERT 시점에 배송지 데이터를 복사해 스냅샷으로 저장. 이후 회원 정보 변경과 무관하게 주문 이력 데이터 일관성 확보.

---

### 02. 클레임 승인 · 재고 반영 시점 분리

**문제**
초기 설계에서 관리자가 승인 버튼을 클릭하는 즉시 결제 취소 및 재고 복구가 발생. 잘못 승인했을 경우 되돌리기 어려운 구조.

**해결**
클레임 처리를 3단계로 분리.

```
REQUEST (사용자 신청)
  → APPROVED (관리자 승인 — 처리 대기 상태)
  → COMPLETED (관리자 처리완료 — 재고 복구 + 결제 취소 실제 실행)
```

승인(APPROVED)과 실제 처리(COMPLETED)를 별도 단계로 나눔으로써, 관리자가 한 번 더 확인 후 재고·결제 상태를 변경하도록 개선.

---

### 03. 동시 요청 시 다른 사용자의 화면으로 이동할 수 있는 구조 — 서블릿 스레드 모델

**문제**
혼자 테스트할 때는 문제가 없지만, 동시 요청이 들어오면 이동할 페이지가 다른 요청의 값으로 바뀌거나
DB 커넥션이 반납되지 않고 남을 수 있는 구조였음.

**원인**
`FrontController.init()`에서 컨트롤러 객체를 미리 하나씩 만들어 Map에 넣고 모든 요청이 공유했음.
그런데 Tomcat은 요청을 여러 스레드로 동시에 처리하고, 공유되는 객체 안에 요청별 상태가 필드로 있었음.

```java
// AbstractController — 요청마다 달라야 하는 값이 필드
private boolean isRedirect;
private String viewPage;

// *DAO_imple — 컨트롤러의 필드로 공유됨
private Connection conn;
private PreparedStatement pstmt;
private ResultSet rs;
```

```
스레드 A: setViewPage("login.sp")          ─┐
스레드 B: setViewPage("/WEB-INF/index.jsp") │ 같은 객체의 같은 필드
스레드 A: getViewPage() → "/WEB-INF/index.jsp" ← B의 값
```

DAO도 마찬가지로 A가 얻은 `conn`을 B가 덮어쓰면 A의 커넥션은 아무도 닫지 않아 풀에서 새고,
A가 먼저 `close()`하면 B가 쓰던 `ResultSet`이 닫혀 SQLException이 발생할 수 있음.

**해결**
`init()`에서는 클래스 정보만 읽어두고, 요청마다 컨트롤러를 새로 생성하도록 변경.
컨트롤러가 가진 필드와 DAO가 그 요청 전용이 되어 스레드 간에 섞이지 않음.
필터(`RememberMeFilter`)의 DAO도 필드에서 `doFilter()` 지역변수로 옮김.

```java
// 변경 전: Map<String, Object>  — 객체 공유
// 변경 후: Map<String, Class<? extends AbstractController>>  — 클래스만 공유
AbstractController action = cls.getDeclaredConstructor().newInstance();
```

**배운 점**
Spring 빈이 기본 싱글톤이라 상태(필드)를 두지 않는 것, Spring 컨트롤러가 뷰 이름을 필드가 아닌 리턴값으로
돌려주는 것이 같은 이유라는 것을 이해함.

---

### 04. 클레임 처리완료 부분 성공 — 트랜잭션 적용

**문제**
처리완료 시 `tbl_order_detail` → `tbl_order` → `tbl_product` 3개 테이블을 순서대로 UPDATE 하는데,
autoCommit 상태라 중간에 실패하면 "클레임은 완료인데 재고는 복구 안 됨" 같은 상태가 남을 수 있었음.
또 같은 건을 두 번 처리완료하면 재고가 두 번 복구될 수 있었음.

**해결**

```java
conn.setAutoCommit(false);
// SELECT ... WHERE odrdetailno = ? AND claim_status = 'APPROVED' FOR UPDATE
// UPDATE tbl_order_detail / tbl_order / tbl_product
if (n1 == 1 && n2 == 1 && n3 == 1) conn.commit();
else                               conn.rollback();
// finally: conn.setAutoCommit(true) 로 복구 후 풀에 반납
```

- 3개 UPDATE를 하나의 트랜잭션으로 묶어 전부 성공할 때만 commit
- `claim_status = 'APPROVED'` 조건으로 처리대기 건만 처리 → 중복 처리 시 재고 이중 복구 방지
- `FOR UPDATE` 행 잠금으로 관리자 두 명이 동시에 처리하는 경우도 방지

<br>

---

## [배포] 정적 호스팅(Netlify) 환경에서의 JSP 구동 실패 분석 - 1

**문제**
: Netlify를 통해 프로젝트 배포 시 '404 Page Not Found' 에러가 발생하며 사이트가 정상적으로 열리지 않음.

**원인 분석**
: Netlify는 HTML/JS 기반의 **정적 호스팅** 서비스이나, 본 프로젝트는 **Tomcat(WAS)**과
**JVM** 환경이 필요한 동적 웹 애플리케이션(JSP/Servlet)임을 파악.
JSP는 서버에서 서블릿으로 변환·실행되어야 HTML이 만들어지는데, 정적 호스팅에는 이를 실행할 서블릿 컨테이너가 없음.

**해결 방안**
: 정적/동적 서버의 차이를 기술적으로 분석하고, 서버 사이드 실행이 가능한 VPS 환경으로 이전.

---

## [배포] Vultr + Tomcat + Oracle XE(Docker) 환경 배포 - 2

**해결**
: Vultr VPS 환경에서 Ubuntu 서버를 직접 구성하고, Tomcat + Oracle XE(Docker) 기반으로 프로젝트를 재배포함.

**배포 환경**
- Vultr Ubuntu 24.04 LTS
- Apache Tomcat 10
- Oracle XE 18c (Docker)
- Nginx Reverse Proxy
- Gabia Domain
- Certbot HTTPS(SSL)

**구성 흐름**

```text
[ Client ]
     ↓ HTTPS
[ Nginx ]
     ↓ 127.0.0.1:8080
[ Tomcat 10 ]  ← WAR 배포, context.xml 에 JNDI DataSource 정의
     ↓ JDBC
[ Oracle XE Docker ]
```

### 배포 경험 및 학습 내용

- Vultr VPS 환경에서 Ubuntu 서버 직접 구성
- Tomcat 수동 설치 및 WAR 배포 경험
- Docker 기반 Oracle XE 컨테이너 운영
- Nginx Reverse Proxy 구성 및 포트 포워딩 설정
- Gabia 도메인 연결 및 DNS 설정
- Certbot 기반 HTTPS(SSL) 인증서 적용
- `context.xml` 기반 JDBC DataSource 설정
- Linux(Ubuntu) 환경에서 방화벽(`ufw`) 및 서버 프로세스 관리 경험

### Trouble Shooting

전체 과정과 상세 원인은 [배포 과정 정리](./docs/deploy-vultr.md) 문서에 있습니다.

| 문제 | 해결 |
|---|---|
| Oracle XE 21c 컨테이너 메모리 부족 (`Exited 224`) | `oracle-xe:18-slim` 경량 이미지로 변경 |
| SQL Import 시 `ORA-00942` 발생 | 애플리케이션 전용 유저 생성 후 Import |
| 일부 테이블 누락 | `DBMS_METADATA.GET_DDL` 기반 수동 생성 |
| Netlify 배포 실패 | VPS 기반 동적 서버 환경으로 전환 |
| 운영 서버에서 소셜 로그인 후 흰 화면 | `ROOT.war` 배포로 Context Path가 `/`가 되었는데 OAuth 콜백 URL에 `/SemiProject`가 남아 있었음 → Redirect URI를 운영 도메인 기준으로 통일 |

<br>

## 보완 필요

- **DAO 구조**: 지금은 요청마다 DAO를 새로 만들어 안전하지만, DAO가 `conn/pstmt/rs`를 필드로 갖는 구조 자체는 남아 있음.
  메서드 안 지역변수 + `try-with-resources`로 바꾸면 DAO를 공유해도 안전하고 매 요청 JNDI 조회도 줄일 수 있음.
- **부분 클레임 결제 상태**: 주문 상품 1개만 클레임 처리완료해도 `tbl_order.payment_status`가 주문 전체 결제취소(2)로 바뀜.
  부분 취소 상태를 따로 두거나, 주문의 모든 상품이 COMPLETED일 때만 결제취소로 바꾸는 처리가 필요함.

<br>

## 프로젝트 구조 (담당 영역 중심)

```
src/main/java/
 ├── sp/common/controller/
 │   ├── FrontController.java          # @WebServlet(*.sp) 유일한 서블릿, 요청 분배
 │   ├── AbstractController.java       # viewPage / isRedirect / checkLogin 공통
 │   └── InterCommand.java             # execute(request, response)
 └── hk/
     ├── login/
     │   ├── controller/
     │   │   ├── LoginController.java          # GET: 화면 / POST: 로그인 처리
     │   │   ├── LogoutController.java
     │   │   ├── IdleReleaseController.java    # 휴면 해제
     │   │   ├── NaverLoginStartController.java
     │   │   ├── NaverCallbackController.java
     │   │   ├── KakaoLoginStartController.java
     │   │   ├── KakaoCallbackController.java
     │   │   ├── SocialJoinEndController.java  # 소셜 신규 회원 추가정보
     │   │   ├── IdFindController.java
     │   │   ├── PwdFindController.java
     │   │   ├── VerifyCertificationController.java
     │   │   ├── PwdResetController.java
     │   │   └── PwdResetEndController.java
     │   └── filter/
     │       └── RememberMeFilter.java         # 자동 로그인 (쿠키 토큰 → 세션 복원)
     ├── member/
     │   ├── controller/
     │   │   ├── RegisterController.java       # 회원가입
     │   │   ├── IdCheckController.java        # AJAX 아이디 중복 검사 (JSON 응답)
     │   │   ├── MemberWithdrawController.java
     │   │   ├── OrderListController.java      # 주문 목록 (페이징 + 필터)
     │   │   ├── OrderDetailController.java    # 주문 상세
     │   │   ├── OrderCancelPopupController.java
     │   │   └── OrderCancelRequestController.java
     │   ├── domain/MemberDTO.java
     │   └── model/
     │       ├── MemberDAO.java (interface)
     │       └── MemberDAO_imple.java
     ├── order/
     │   ├── domain/                           # OrderDTO, OrderDetailDTO
     │   └── model/
     │       ├── OrderDAO.java (interface)
     │       └── OrderDAO_imple.java           # 클레임 처리완료 트랜잭션
     ├── admin/controller/
     │   ├── AdminClaimListController.java
     │   ├── AdminClaimApproveController.java
     │   ├── AdminClaimRejectController.java
     │   ├── AdminClaimCompleteController.java
     │   ├── AdminMemberListController.java
     │   ├── AdminMemberDetailController.java
     │   ├── AdminMemberSmsSend.java
     │   ├── IdleMemberController.java
     │   ├── IdleMemberReleaseController.java
     │   ├── MemberAdminMemoUpdateController.java
     │   └── AdminMemberMainController.java    # 대시보드 + Chart.js
     └── mail/controller/
         └── GoogleMail.java                   # Gmail SMTP

src/main/webapp/WEB-INF/
 ├── Command.properties                        # URI → 컨트롤러 매핑
 ├── hk_login/  hk_member/  hk_admin/          # 담당 화면 JSP (브라우저 직접 접근 불가)
 ├── msg.jsp                                   # 공통 알림 후 이동
 └── error.jsp                                 # 공통 에러 화면
```

<br>

---

## 메인 화면

<img src="./images/SISEON.png" width="800"/>
