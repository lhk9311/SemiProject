# OAuth 2.0 소셜 로그인 흐름 분석 (네이버 · 카카오)

SISEON에서 프레임워크 없이 직접 구현한 소셜 로그인을 요청 단위로 따라가며 정리한 문서입니다.
네이버를 기준으로 설명하고, 카카오와 다른 점은 따로 표시했습니다.

- 관련 코드: `hk/login/controller/NaverLoginStartController.java`, `NaverCallbackController.java`, `KakaoLoginStartController.java`, `KakaoCallbackController.java`, `SocialJoinEndController.java`
- 원문: [Tistory 블로그](https://lhk9311.tistory.com/18) (DevTools 캡처 포함)
- 공식 문서: [네이버 로그인 개발가이드](https://developers.naver.com/docs/login/devguide/devguide.md)

## 목차

1. [OAuth 2.0이란](#1-oauth-20이란)
2. [전체 흐름](#2-전체-흐름)
3. [1단계: 로그인 요청 → 네이버 인증 화면](#3-1단계-로그인-요청--네이버-인증-화면)
4. [2단계: 콜백 처리 → 회원 처리](#4-2단계-콜백-처리--회원-처리)
5. [시퀀스 다이어그램](#5-시퀀스-다이어그램)
6. [보완점](#6-보완점)
7. [Spring Security OAuth2와 비교](#7-spring-security-oauth2와-비교)

---

## 1. OAuth 2.0이란

제3자 서비스(네이버, 카카오 등)에 사용자 인증을 위임하는 프로토콜입니다.
우리 서버가 비밀번호를 직접 받지 않고, 네이버가 대신 인증한 뒤 "이 사용자 정보를 조회해도 된다"는 권한(Access Token)을 우리 서버에 줍니다.

### 4가지 역할

| 역할 | 설명 | 이 프로젝트에서는 |
|---|---|---|
| Resource Owner | 인증을 허락하는 주체 | 쇼핑몰 이용자 |
| Client | 인증을 요청하는 서비스 | SISEON 서버 |
| Authorization Server | 인증을 처리하고 토큰을 발급하는 서버 | 네이버 로그인 서버 (`nid.naver.com`) |
| Resource Server | 사용자 정보를 가진 서버 | 네이버 회원 프로필 API (`openapi.naver.com`) |

### Authorization Code Grant

소셜 로그인에서 가장 많이 쓰는 방식입니다.

```text
① 사용자가 소셜 로그인 버튼 클릭
② 우리 서버 → 네이버 인증 서버로 302 Redirect
③ 사용자가 네이버에서 로그인 + 동의
④ 네이버 → 우리 callback URL로 Authorization Code 전달 (302 Redirect)
⑤ 우리 서버 → 네이버: Code로 Access Token 교환 (서버 간 직접 통신)
⑥ 우리 서버 → 네이버: Access Token으로 사용자 정보 조회
⑦ 우리 서비스 회원 처리 (신규/기존 분기)
```

**왜 Code를 받고 다시 Token으로 바꾸는 2단계인가**
Code는 브라우저 주소창(URL)을 거쳐 전달되기 때문에 노출될 수 있습니다.
그래서 Code는 한 번만 쓸 수 있고 수명이 짧게 만들고, 실제 권한인 Access Token은 `client_secret`과 함께 서버끼리만 주고받습니다.
Code가 탈취되어도 `client_secret`이 없으면 토큰으로 바꿀 수 없습니다.

## 2. 전체 흐름

```text
[브라우저가 중간에서 전달 — DevTools Network 탭에서 보임]
① 로그인 버튼 클릭
② GET /naverLoginStart.sp  → 302 → 네이버 authorize URL
③ 네이버 로그인 + 동의 화면
④ 네이버 → 302 → /naverCallback.sp?code=...&state=...

[서버끼리 직접 통신 — Network 탭에서 안 보임]
⑤ 우리 서버 → 네이버 Token API     (code → access_token)
⑥ 우리 서버 → 네이버 UserInfo API  (access_token → 사용자 정보)

[우리 서버 내부 처리]
⑦ DB에서 naver_{id} 회원 조회 (없으면 임시 회원 INSERT)
⑧ 탈퇴 / 휴면 / 추가정보 필요 / 정상 로그인 분기
```

①~④는 브라우저가 redirect를 따라가며 요청을 전달하고, ⑤~⑥은 `NaverCallbackController` 안에서 `HttpURLConnection`으로 우리 서버가 직접 호출합니다.
그래서 ⑤ 이후는 F12 Network 탭에 나타나지 않습니다.

## 3. 1단계: 로그인 요청 → 네이버 인증 화면

### (1) loginSelect.jsp — 버튼 클릭

```jsp
<button type="button" class="btn btn-social btn-naver btn-block"
        onclick="location.href='<%=ctxPath%>/naverLoginStart.sp'">
    <i class="fas fa-leaf"></i> 네이버로 로그인
</button>
```

`location.href`로 `GET /naverLoginStart.sp` 요청이 가고, FrontController가 `NaverLoginStartController`를 실행합니다.

### (2) NaverLoginStartController

```java
// 1. CSRF 방지용 state 생성 후 세션에 저장
String state = UUID.randomUUID().toString();
HttpSession session = request.getSession();
session.setAttribute("NAVER_STATE", state);

// 2. 네이버 인증 URL 생성
String apiURL = "https://nid.naver.com/oauth2.0/authorize"
              + "?response_type=code"
              + "&client_id=" + clientId
              + "&redirect_uri=" + redirectURI     // URLEncoder.encode 된 값
              + "&state=" + state;

// 3. 302 Redirect
super.setRedirect(true);
super.setViewPage(apiURL);
```

| 항목 | 설명 |
|---|---|
| `state` | UUID 랜덤 문자열 (예: `b682b3b4-84f4-4b52-a5c9-...`). CSRF 방지용 |
| `session.setAttribute` | 콜백에서 비교하기 위해 서버에 미리 저장 |
| `response_type=code` | Authorization Code 방식 지정 |
| `redirect_uri` | 인증 후 네이버가 돌려보낼 주소. 개발자센터에 등록된 값과 **완전히 같아야** 함 |
| `setRedirect(true)` | FrontController가 `response.sendRedirect()` 호출 → 302 + `Location` 헤더 |

### (3) 브라우저에서 일어나는 일 (DevTools로 확인)

`/naverLoginStart.sp` 응답은 302이고, `Location` 헤더에 네이버 authorize URL이 들어 있습니다.
브라우저는 그 주소로 다시 요청을 보냅니다. 302 Redirect는 서버가 직접 페이지를 옮기는 게 아니라 **브라우저에게 이 주소로 다시 요청하라고 알려주는 응답**입니다.

이후 네이버 서버가 처리합니다.

```text
① client_id 유효성 확인 (등록된 앱인지)
② redirect_uri 일치 확인 (등록된 주소인지)
③ 사용자 로그인 여부 확인 → 미로그인이면 로그인 페이지
④ 동의 화면 출력
⑤ 동의 완료 → redirect_uri 로 code, state 를 붙여 302
```

> **카카오는 다른 점**: `KakaoLoginStartController`는 `state`를 만들지 않습니다. → [6. 보완점](#6-보완점)

## 4. 2단계: 콜백 처리 → 회원 처리

### (1) 콜백 요청

```text
GET /naverCallback.sp?code=xxxxxxxx&state=b682b3b4-...
```

| 파라미터 | 의미 |
|---|---|
| `code` | 네이버가 발급한 Authorization Code (1회용) |
| `state` | 1단계에서 보낸 값을 네이버가 그대로 돌려준 것 |

### (2) state 검증

```java
String sessionState = (String) session.getAttribute("NAVER_STATE");

if (sessionState == null || state == null || !sessionState.equals(state)) {
    request.setAttribute("message", "잘못된 접근입니다.(state 불일치)");
    request.setAttribute("loc", request.getContextPath() + "/loginSelect.sp");
    super.setRedirect(false);
    super.setViewPage("/WEB-INF/msg.jsp");
    return;
}

if (code == null) { /* 네이버 로그인 실패(code 없음) */ }
```

세션에 저장해 둔 state와 콜백으로 받은 state가 같은지 확인합니다.

**CSRF 공격 예시**
공격자가 자기 네이버 계정으로 받은 `code`를 넣은 콜백 URL을 피해자에게 클릭하게 하면, state 검증이 없을 경우 피해자 브라우저가 **공격자 계정으로 로그인**됩니다.
state는 "이 콜백은 이 브라우저(세션)가 시작한 로그인의 응답이 맞다"를 확인하는 값이라, 피해자 세션에는 그 state가 없어서 차단됩니다.

### (3) Access Token 발급 (서버 → 네이버)

```java
String tokenUrl = "https://nid.naver.com/oauth2.0/token"
                + "?grant_type=authorization_code"
                + "&client_id=" + clientId
                + "&client_secret=" + clientSecret
                + "&code=" + code
                + "&state=" + state;

String tokenResult = requestGET(tokenUrl);   // HttpURLConnection 으로 직접 호출
```

```json
{
  "access_token": "AAAAAAA",
  "refresh_token": "BBBBBBB",
  "token_type": "bearer",
  "expires_in": "3600"
}
```

여기서부터는 브라우저가 관여하지 않습니다. 이 시점은 **로그인이 된 게 아니라, 네이버 API를 호출할 수 있는 권한을 받은 상태**입니다.

### (4) 사용자 정보 조회 (서버 → 네이버)

```java
String userInfoUrl = "https://openapi.naver.com/v1/nid/me";
String userResult  = requestGETWithToken(userInfoUrl, accessToken);

// requestGETWithToken 내부
con.setRequestProperty("Authorization", "Bearer " + accessToken);
```

```json
{
  "response": {
    "id": "AAAAAAA",
    "name": "홍길동",
    "email": "test@naver.com",
    "mobile": "010-1234-5678"
  }
}
```

네이버가 Bearer 토큰을 검증하고 사용자 정보를 돌려줍니다.

```java
String userid = "naver_" + socialId;   // 일반 가입 회원 ID와 겹치지 않도록 prefix
String name   = res.optString("name", "네이버회원");
String email  = res.optString("email", "");
String mobile = res.optString("mobile", "");
```

네이버 계정을 그대로 회원으로 쓰는 게 아니라, 네이버 고유 ID로 우리 서비스 회원을 만들어 연결합니다.

### (5) DB 처리 및 분기

```java
MemberDTO member = mdao.getMemberByUserid(userid);

if (member == null) {                                 // 최초 소셜 로그인
    mdao.insertSocialTempMember(userid, name, email, mobile);
    member = mdao.getMemberByUserid(userid);
}
```

이후 분기 순서

| 순서 | 조건 | 처리 |
|---|---|---|
| 1 | `status == 0` | 탈퇴 회원 → `msg.jsp` 안내 |
| 2 | `idle == 1` | 휴면 회원 → `idleAccount.jsp` (휴면 해제) |
| 3 | `detailaddress == "추가입력필요"` | 임시 회원 → `socialJoin.jsp` (배송지 등 추가 입력) |
| 4 | 그 외 | `session.setAttribute("loginuser", member)` → `mypage.sp`로 redirect |

**설계 의도**
네이버가 주는 정보(id, 이름, 이메일, 전화번호)만으로는 쇼핑몰에 필요한 배송지 같은 정보가 부족합니다.
그래서 최초 소셜 로그인 때는 임시 회원(`detailaddress = '추가입력필요'`)을 만들고 추가 정보를 받습니다(`SocialJoinEndController`).
다음부터는 네이버 인증만 거치면 추가 입력 없이 바로 로그인됩니다.

| 상황 | 처리 |
|---|---|
| 최초 소셜 로그인 | 임시 회원 생성 → 추가 정보 입력 → 로그인 |
| 추가 정보 입력 전에 이탈했다가 재로그인 | 임시 회원 존재 → 다시 추가 정보 입력 화면 |
| 가입 완료 후 소셜 로그인 | 네이버 인증 후 바로 세션 저장 → 마이페이지 |

## 5. 시퀀스 다이어그램

```mermaid
sequenceDiagram
    autonumber
    participant U as Browser
    participant S as SISEON (Tomcat)
    participant NA as 네이버 인증 서버
    participant NR as 네이버 API 서버
    participant DB as Oracle

    U->>S: GET /naverLoginStart.sp
    S->>S: state 생성, session 저장
    S-->>U: 302 Location: nid.naver.com/oauth2.0/authorize
    U->>NA: GET /authorize?client_id&redirect_uri&state
    NA-->>U: 로그인 / 동의 화면
    U->>NA: 로그인 + 동의
    NA-->>U: 302 Location: /naverCallback.sp?code&state
    U->>S: GET /naverCallback.sp?code&state
    S->>S: session state == 파라미터 state 검증

    Note over S,NR: 여기부터 브라우저를 거치지 않음
    S->>NA: GET /oauth2.0/token (code, client_secret)
    NA-->>S: access_token
    S->>NR: GET /v1/nid/me (Authorization: Bearer)
    NR-->>S: id, name, email, mobile

    S->>DB: SELECT naver_{id}
    alt 회원 없음 (최초)
        S->>DB: INSERT 임시 회원 (추가입력필요)
        S-->>U: forward socialJoin.jsp
    else 탈퇴 / 휴면
        S-->>U: forward msg.jsp / idleAccount.jsp
    else 기존 회원
        S->>S: session.setAttribute("loginuser")
        S-->>U: 302 /mypage.sp
    end
```

## 6. 보완점

코드를 다시 보면서 확인한 개선할 부분입니다.

**해결함: 키 하드코딩**
처음에는 client_id, client_secret, redirect_uri를 컨트롤러에 문자열로 적어 두었고, 공개 저장소에 그대로 올라가 있었습니다.
지금은 커밋에서 제외되는 `secret.properties`로 분리하고 `AppConfig.get("naver.client-secret")`처럼 읽어 옵니다.
redirect_uri도 같은 파일로 옮겨서 로컬/운영 환경이 바뀌어도 코드를 고치지 않아도 됩니다.

**남은 보완점**

| 항목 | 현재 | 문제 | 개선 |
|---|---|---|---|
| 카카오 state | 없음 | 카카오 로그인은 CSRF 방어가 없음 | 네이버와 동일하게 state 생성·검증 추가 |
| state 재사용 | 검증 후에도 세션에 남아 있음 | 같은 state로 콜백을 여러 번 처리할 수 있음 | 검증 직후 `session.removeAttribute("NAVER_STATE")` |
| 세션 고정 | 로그인 전 세션 ID를 그대로 사용 | 로그인 전에 공격자가 심어둔 세션 ID가 로그인 후에도 유효 | 로그인 성공 시 `request.changeSessionId()` |
| 토큰 요청 방식 | GET + 쿼리스트링에 `client_secret` | URL은 서버/프록시 로그에 남기 쉬움 | POST 본문(`application/x-www-form-urlencoded`)으로 전송 |

## 7. Spring Security OAuth2와 비교

세미(SISEON)에서는 구현할 때 기능에만 집중해서 브라우저와 서버 사이에 어떤 요청이 오가는지 잘 몰랐습니다.
흐름을 다시 뜯어보면서 다음을 이해했습니다.

- 302 Redirect는 브라우저가 `Location` 헤더 주소로 다시 요청하게 하는 응답이라는 것
- state가 세션에 저장되고 콜백에서 비교되는 이유 (CSRF)
- code → token 교환을 브라우저 없이 서버끼리 하는 이유

파이널 프로젝트(CIEL)에서는 Spring Security OAuth2를 사용했는데, 세미에서 직접 구현한 부분을 프레임워크가 대신 처리했습니다.

| 처리 단계 | SISEON (직접 구현) | CIEL (Spring Security OAuth2) |
|---|---|---|
| authorize URL 생성 + Redirect | `NaverLoginStartController` | `/oauth2/authorization/naver` 요청 시 자동 |
| state 생성 + 검증 | 세션에 직접 저장·비교 | 자동 |
| code → access_token 교환 | `requestGET()`으로 직접 HTTP 호출 | 자동 |
| UserInfo API 호출 | `requestGETWithToken()`으로 직접 호출 | 자동 (`OAuth2User`로 전달) |
| DB 조회 / 회원 생성 / 분기 | `NaverCallbackController` | `CustomOAuth2UserService.loadUser()` |
| 설정 | 컨트롤러 안 문자열 | `application.yml` |

```yaml
# CIEL application.yml
spring:
  security:
    oauth2:
      client:
        registration:
          naver:
            client-id: ${NAVER_CLIENT_ID}
            client-secret: ${NAVER_CLIENT_SECRET}
            redirect-uri: "{baseUrl}/login/oauth2/code/naver"
            authorization-grant-type: authorization_code
            scope: name, email, mobile
        provider:
          naver:
            authorization-uri: https://nid.naver.com/oauth2.0/authorize
            token-uri: https://nid.naver.com/oauth2.0/token
            user-info-uri: https://openapi.naver.com/v1/nid/me
            user-name-attribute: response
```

```java
@Service
@RequiredArgsConstructor
public class CustomOAuth2UserService implements OAuth2UserService<OAuth2UserRequest, OAuth2User> {

    private final MemberService memberService;
    private final DefaultOAuth2UserService delegate = new DefaultOAuth2UserService();

    @Override
    public OAuth2User loadUser(OAuth2UserRequest userRequest) throws OAuth2AuthenticationException {

        // 여기까지 오면 state 검증, token 교환, UserInfo 조회가 이미 끝난 상태
        OAuth2User oauth2User = delegate.loadUser(userRequest);

        String registrationId = userRequest.getClientRegistration().getRegistrationId();
        OAuth2UserInfo userInfo = OAuth2UserInfoFactory.of(registrationId, oauth2User.getAttributes());

        // 세미의 NaverCallbackController 회원 처리와 같은 역할
        MemberDTO memberDto = memberService.findOrCreateSocialMember(
                userInfo.getSocialProvider(),
                userInfo.getProviderUserId(),
                userInfo.getEmail(),
                userInfo.getName());

        return new OAuth2MemberPrincipal(memberDto, oauth2User.getAttributes() /* ... */);
    }
}
```

CIEL 설정에서 `${NAVER_CLIENT_SECRET}`처럼 secret을 환경변수로 뺀 것이 세미 코드의 하드코딩 문제를 해결한 방식이기도 합니다.

**정리**
프레임워크는 OAuth 프로토콜 처리(URL 생성, state, 토큰 교환, 사용자 정보 조회)를 대신해 줄 뿐입니다.
우리 서비스 회원과 연결하는 로직(조회, 생성, 분기)은 여전히 직접 작성해야 합니다.
세미에서 직접 구현해 봤기 때문에 프레임워크가 무엇을 대신해 주는지 체감할 수 있었습니다.

**참고**
네이버 개발자센터 검수 전이라 등록된 테스터 계정으로만 소셜 로그인이 가능합니다.
