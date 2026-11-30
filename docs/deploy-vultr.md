# JSP/Servlet + Tomcat + Oracle XE(Docker) Vultr 배포 정리

로컬에서만 실행되던 SISEON(JSP/Servlet) 프로젝트를 외부에서 접속 가능하게 배포하고 DB까지 연동한 과정입니다.
서버 1대에 웹(Tomcat)과 DB(Oracle XE)를 함께 올렸습니다.

- 최초 배포: 2026-04-23
- 원문: [Tistory 블로그](https://lhk9311.tistory.com/6) (스크린샷 포함)

## 목차

1. [Vultr를 선택한 이유와 전체 구조](#1-vultr를-선택한-이유와-전체-구조)
2. [서버 생성](#2-서버-생성)
3. [WAR 파일 생성](#3-war-파일-생성)
4. [Tomcat 설치](#4-tomcat-설치)
5. [방화벽 설정](#5-방화벽-설정)
6. [WinSCP로 WAR 업로드](#6-winscp로-war-업로드)
7. [Docker 설치 + Oracle XE 컨테이너 실행](#7-docker-설치--oracle-xe-컨테이너-실행)
8. [DB 유저 생성 + 데이터 임포트](#8-db-유저-생성--데이터-임포트)
9. [Tomcat context.xml DB 연결 설정](#9-tomcat-contextxml-db-연결-설정)
10. [도메인 연결 (가비아)](#10-도메인-연결-가비아)
11. [Nginx 리버스 프록시](#11-nginx-리버스-프록시)
12. [HTTPS 적용 (Certbot)](#12-https-적용-certbot)
13. [트러블슈팅](#13-트러블슈팅)
14. [처음부터 다시 한다면 (권장 순서)](#14-처음부터-다시-한다면-권장-순서)
15. [보완점 (보안)](#15-보완점-보안)
16. [비용](#16-비용)

---

## 1. Vultr를 선택한 이유와 전체 구조

AWS는 많은 부분이 자동화되어 있는 반면, Vultr는 기본 VPS만 제공하고 웹서버(Nginx), WAS(Tomcat), DB를 직접 설치·설정해야 합니다.
단순히 배포해보는 것보다 서버 구조를 이해하는 것이 목적이었기 때문에 Vultr를 선택했습니다.

배포는 두 단계로 진행했습니다.

1. 1차 배포 — DB 없이 Tomcat + WAR만 올림 (화면만 동작)
2. 2차 배포 — Docker + Oracle XE + context.xml 설정 후 DB 연동

최종 구조

```text
[ Browser ]
     ↓ HTTPS (443)
[ Nginx ]                         ← 리버스 프록시, SSL 종료
     ↓ http://127.0.0.1:8080
[ Tomcat 10 ]                     ← ROOT.war 실행 (Context Path = /)
     ↓ JDBC (JNDI DataSource, 127.0.0.1:1521)
[ Docker: Oracle XE 18c ]
```

Tomcat과 Oracle XE가 같은 서버에 있기 때문에 DB 접속 주소를 `127.0.0.1`(localhost)로 쓸 수 있습니다.

**왜 Docker로 Oracle을 띄웠나**
Ubuntu에 Oracle XE를 직접 설치하면 의존성 문제가 복잡합니다. Docker 컨테이너(격리된 실행 환경)로 띄우면 이미지 하나로 설치가 끝납니다.

## 2. 서버 생성

| 항목 | 값 |
|---|---|
| Cloud | Vultr |
| OS | Ubuntu 24.04 LTS |
| Region | Seoul |
| CPU / RAM | 1 vCPU / 2GB |
| Storage | 55GB SSD |
| Network | Public IP |

처음에는 1GB로 생성했지만 Oracle XE 메모리를 고려해 2GB로 업그레이드했습니다.
(Vultr 콘솔 → Settings → Change Plan → 1 vCPU, 2048MB, 55GB SSD, $10/mo)

## 3. WAR 파일 생성

Eclipse에서 프로젝트 우클릭 → Export → WAR file → 저장 경로 지정.

WAR(Web Application Archive)는 웹 애플리케이션을 압축 파일 하나로 묶은 것입니다.
Tomcat의 `webapps/`에 넣으면 자동으로 압축이 풀리고 배포됩니다.

**파일 이름이 곧 Context Path**

| WAR 파일명 | 접속 주소 |
|---|---|
| `SemiProject.war` | `http://도메인/SemiProject/index.sp` |
| `ROOT.war` | `http://도메인/index.sp` |

운영 서버에서는 `ROOT.war`로 배포했습니다. 이 차이 때문에 OAuth 콜백 문제가 생겼습니다 → [트러블슈팅 13-4](#13-4-소셜-로그인-콜백-실패--context-path-불일치)

## 4. Tomcat 설치

PuTTY로 서버 접속 (Host: 서버 IP, User: root) 후 진행했습니다.

```bash
apt update

cd /root
wget https://archive.apache.org/dist/tomcat/tomcat-10/v10.1.40/bin/apache-tomcat-10.1.40.tar.gz
tar -xvf apache-tomcat-10.1.40.tar.gz
mv apache-tomcat-10.1.40 tomcat10

cd /root/tomcat10/bin
./startup.sh
```

Tomcat 10은 Jakarta EE(`jakarta.servlet.*`) 기반이라, `javax.servlet`을 쓰는 프로젝트는 Tomcat 9를 써야 합니다.
이 프로젝트는 `jakarta.servlet`을 사용하므로 Tomcat 10.1을 사용했습니다.

## 5. 방화벽 설정

```bash
ufw allow 22      # SSH — enable 전에 반드시 열어둘 것 (안 열면 접속이 끊김)
ufw allow 8080    # 1차 배포 시 Tomcat 직접 접속용
ufw enable
```

브라우저에서 `http://서버IP:8080` 접속 시 Tomcat 기본 페이지가 나오면 성공입니다.

> Nginx를 붙인 뒤에는 8080을 닫아야 합니다 → [15. 보완점](#15-보완점-보안)

## 6. WinSCP로 WAR 업로드

WinSCP는 SFTP로 로컬 PC와 서버 간 파일을 주고받는 도구입니다. 접속 정보는 PuTTY와 같습니다.
왼쪽(로컬)의 WAR 파일을 오른쪽(서버)의 `/root/tomcat10/webapps/`로 드래그하면 Tomcat이 자동 배포합니다.

여기까지가 1차 배포(화면만 동작, DB 미연동)입니다.

## 7. Docker 설치 + Oracle XE 컨테이너 실행

```bash
apt update
apt install -y docker.io
docker --version
```

```bash
docker run -d \
  --name oracle-xe \
  -p 127.0.0.1:1521:1521 \
  -e ORACLE_PASSWORD=<system 비밀번호> \
  gvenzl/oracle-xe:18-slim
```

- `-p 127.0.0.1:1521:1521` : 서버의 1521 포트를 컨테이너의 1521 포트에 연결(포트 포워딩).
  앞에 `127.0.0.1:`을 붙이면 서버 내부(Tomcat)에서만 접속할 수 있습니다.
  처음에는 `-p 1521:1521`로 실행했는데, 이러면 DB가 인터넷에 열립니다 → [15. 보완점](#15-보완점-보안)
- `21-slim`은 메모리 부족으로 실행되지 않아 `18-slim`을 사용했습니다 → [트러블슈팅 13-1](#13-1-oracle-xe-21c-컨테이너-즉시-종료-exited-224)

## 8. DB 유저 생성 + 데이터 임포트

### 8-1. 로컬 DB 덤프 (SQL Developer)

도구 → 데이터베이스 익스포트로 로컬 스키마를 `.sql` 파일로 내보냈습니다.

### 8-2. 애플리케이션 전용 DB 유저 생성

```bash
docker exec -it oracle-xe sqlplus system/<system 비밀번호>@//localhost:1521/XE
```

```sql
CREATE USER SEMI_ORAUSER1 IDENTIFIED BY <비밀번호>;
GRANT CONNECT, RESOURCE TO SEMI_ORAUSER1;
ALTER USER SEMI_ORAUSER1 QUOTA UNLIMITED ON USERS;
EXIT;
```

당시에는 `GRANT ALL PRIVILEGES`를 줬는데, 이는 DBA급 권한이라 애플리케이션 계정에는 과합니다.
테이블·시퀀스를 만들고 쓰는 데는 `CONNECT, RESOURCE` + 테이블스페이스 할당량이면 충분합니다.

### 8-3. SQL 파일 업로드 및 임포트

WinSCP로 `.sql` 파일을 `/root/`에 올린 뒤 실행합니다.

```bash
# 임포트 (파일명은 실제 파일명으로)
docker exec -i oracle-xe sqlplus SEMI_ORAUSER1/<비밀번호>@//localhost:1521/XE < /root/semi_export.sql

# 확인
docker exec -it oracle-xe sqlplus SEMI_ORAUSER1/<비밀번호>@//localhost:1521/XE
```

```sql
SELECT TABLE_NAME FROM USER_TABLES;   -- 29 rows selected 확인
```

`docker exec -i`의 `-i`는 표준입력을 컨테이너로 넘기는 옵션입니다. 서버에 있는 `.sql` 파일 내용이 `<`로 컨테이너 안의 sqlplus에 전달됩니다.

## 9. Tomcat context.xml DB 연결 설정

코드는 DB 접속 정보를 직접 갖고 있지 않고, Tomcat에 등록된 커넥션 풀을 JNDI 이름으로 찾아서 씁니다.

```java
// *DAO_imple 생성자
Context envContext = (Context) new InitialContext().lookup("java:/comp/env");
ds = (DataSource) envContext.lookup("SemiProject");
```

로컬 Eclipse에서는 프로젝트의 Servers 설정 안 `context.xml`에 이 정보가 있었기 때문에 따로 신경 쓰지 않았습니다.
서버에는 Tomcat을 새로 설치했으므로 `/root/tomcat10/conf/context.xml`에 직접 추가해야 합니다.

```xml
<Context>
    <!-- 기존 내용 유지 -->

    <Resource name="SemiProject"
              auth="Container"
              type="javax.sql.DataSource"
              driverClassName="oracle.jdbc.driver.OracleDriver"
              url="jdbc:oracle:thin:@127.0.0.1:1521:XE"
              username="SEMI_ORAUSER1"
              password="<비밀번호>"
              maxTotal="20"
              maxIdle="10"
              maxWaitMillis="-1" />
</Context>
```

- `name`은 코드의 `lookup("SemiProject")`와 같아야 합니다.
- 커넥션 풀을 Tomcat이 만들기 때문에 Oracle JDBC 드라이버(`ojdbc*.jar`)가 `/root/tomcat10/lib/`에 있어야 합니다.
- `url`이 `127.0.0.1`인 이유: Tomcat과 Oracle 컨테이너가 같은 서버에 있고, 1521 포트가 서버로 포워딩되어 있기 때문입니다.

설정 변경 후 Tomcat 재시작

```bash
cd /root/tomcat10/bin
./shutdown.sh
./startup.sh
```

## 10. 도메인 연결 (가비아)

1. 가비아에서 도메인 구입 (1년, 약 3,000원)
2. My가비아 → DNS 관리 → 도메인 선택 → DNS 설정 → 레코드 추가
   - 타입: `A` / 호스트: `@` / 값: 서버 Public IP / TTL: 기본값
3. DNS 전파까지 5~10분 정도 걸림

## 11. Nginx 리버스 프록시

도메인만 연결하면 `http://도메인:8080/`처럼 포트를 붙여야 합니다.
Nginx를 앞에 두면 80/443으로 받은 요청을 내부의 Tomcat(8080)으로 넘겨줘서, 포트 번호 없이 접속할 수 있고 HTTPS도 Nginx에서 처리할 수 있습니다.

```bash
apt install -y nginx
nginx -v
```

```bash
nano /etc/nginx/sites-available/semi-project
```

```nginx
server {
    listen 80;
    server_name leehankyoung-semi-project.site;

    location / {
        proxy_pass http://127.0.0.1:8080;
        proxy_set_header Host $host;
        proxy_set_header X-Real-IP $remote_addr;
        proxy_set_header X-Forwarded-For $proxy_add_x_forwarded_for;
        proxy_set_header X-Forwarded-Proto $scheme;
    }
}
```

```bash
ln -s /etc/nginx/sites-available/semi-project /etc/nginx/sites-enabled/
nginx -t                    # 문법 검사
systemctl restart nginx
ufw allow 80
```

`X-Forwarded-Proto`는 원래 요청이 https였다는 걸 Tomcat에 알려주는 헤더입니다.
없으면 Tomcat은 모든 요청을 http로 인식해서 `sendRedirect()` 주소가 http로 만들어질 수 있습니다.

## 12. HTTPS 적용 (Certbot)

HTTP는 요청·응답이 평문으로 전송되어 로그인 비밀번호 같은 데이터가 그대로 노출됩니다.
SSL 인증서 발급 방법은 sslforfree(웹에서 발급 후 업로드)와 Certbot(서버에서 명령어로 발급) 두 가지가 있는데, 더 간단한 Certbot을 사용했습니다.

```bash
apt install -y certbot python3-certbot-nginx
certbot --nginx -d leehankyoung-semi-project.site    # 발급 + Nginx 설정 자동 수정
ufw allow 443
```

- Certbot이 Nginx 설정에 443 서버 블록과 http → https 리다이렉트를 자동으로 추가합니다.
- Let's Encrypt 인증서는 90일짜리라 자동 갱신이 필요합니다. 설치 시 갱신 타이머가 등록되며 `certbot renew --dry-run`으로 확인할 수 있습니다.

브라우저의 "주의 요함" 경고가 사라진 것을 확인했습니다.

## 13. 트러블슈팅

### 13-1. Oracle XE 21c 컨테이너 즉시 종료 (Exited 224)

| | |
|---|---|
| 증상 | `gvenzl/oracle-xe:21-slim` 실행 직후 컨테이너가 `Exited (224)`로 종료 |
| 원인 | 메모리 부족 (2GB 서버에서 Tomcat + Oracle 21c 동시 구동 불가) |
| 해결 | 더 가벼운 `18-slim` 이미지로 변경 |
| 확인 방법 | `docker ps -a`로 상태, `docker logs oracle-xe`로 로그 확인 |

### 13-2. 임포트 시 ORA-00942

| | |
|---|---|
| 증상 | system 유저로 `.sql` 임포트 시 `ORA-00942: table or view does not exist` |
| 원인 | 익스포트 파일이 원래 스키마(유저) 기준으로 작성되어 있어 system 스키마와 맞지 않음 |
| 해결 | 애플리케이션 유저(`SEMI_ORAUSER1`)를 먼저 만들고 그 유저로 접속해 임포트 |

### 13-3. TBL_GRADE 테이블 누락

| | |
|---|---|
| 증상 | 임포트 후 로그인 시 `ORA-00942: TBL_GRADE does not exist` |
| 원인 (추정) | 익스포트 스크립트의 테이블 생성 순서와 FK 참조 순서가 맞지 않아 일부 DDL이 실패하고 건너뛰어짐 |
| 해결 | 로컬에서 `DBMS_METADATA.GET_DDL`로 DDL을 추출해 수동 생성 |

```sql
-- 로컬에서 DDL 추출
SELECT DBMS_METADATA.GET_DDL('TABLE', 'TBL_GRADE') FROM DUAL;
```

```sql
-- 서버에서 수동 생성
CREATE TABLE TBL_GRADE (
  GRADE_CODE VARCHAR2(1),
  GRADE_NAME VARCHAR2(30),
  MIN_AMOUNT NUMBER DEFAULT 0,
  SAVE_RATE  NUMBER(3,2) DEFAULT 0.01
);

INSERT INTO TBL_GRADE VALUES ('1', '일반', 0, 0.01);
INSERT INTO TBL_GRADE VALUES ('2', '실버', 500000, 0.03);
INSERT INTO TBL_GRADE VALUES ('3', '골드', 2000000, 0.05);
COMMIT;
```

임포트 직후 `SELECT COUNT(*) FROM USER_TABLES`를 로컬과 비교하면 누락을 바로 알 수 있습니다.

### 13-4. 소셜 로그인 콜백 실패 — Context Path 불일치

2026-05-13, 로그인 인증 구조를 정리하다가 배포 서버에서 카카오/네이버 로그인이 실패하는 것을 발견했습니다.

**1) 최초 증상**
- 카카오: 앱 관리자 설정 오류(KOE006)
- 네이버: "개발자센터에 등록되지 않은 사이트"

OAuth 개발자 콘솔에 배포 서버 주소가 없어서라고 판단하고 Redirect URI를 로컬(`localhost`)에서 서버 IP 기준으로 바꾸고, 콘솔에도 등록한 뒤 재배포했습니다.

**2) 두 번째 증상: 로그인 후 흰 화면**

화면 문제로 생각했지만 Tomcat 로그(`/root/tomcat10/logs/catalina.out`)를 보니 다음과 같았습니다.

```text
>>> /SemiProject/kakaoCallback.sp 은 URI 패턴에 매핑된 클래스는 없습니다. <<<
```

이 메시지는 `FrontController`가 URI에 매핑된 컨트롤러를 못 찾았을 때 남기는 로그입니다.
처음엔 매핑 누락을 의심했지만, 서버의 `WEB-INF/Command.properties`에는 `/kakaoCallback.sp`가 정상 등록되어 있었습니다.

**3) 원인**

```java
// FrontController — 요청 URI에서 Context Path를 잘라낸 나머지로 컨트롤러를 찾음
String key = uri.substring(request.getContextPath().length());
```

| | 로컬 | 운영 |
|---|---|---|
| 배포 형태 | `/SemiProject` 컨텍스트 | `ROOT.war` (컨텍스트 `/`) |
| 콜백 URL (코드) | `.../SemiProject/kakaoCallback.sp` | `.../SemiProject/kakaoCallback.sp` (그대로) |
| Context Path | `/SemiProject` | `""` |
| 매핑 키 | `/kakaoCallback.sp` | `/SemiProject/kakaoCallback.sp` → 매핑 없음 |

OAuth 인증 자체는 성공했지만, 네이버/카카오가 돌려보낸 콜백 주소에 운영 서버에는 없는 `/SemiProject`가 붙어 있어서
매핑 키가 `/SemiProject/kakaoCallback.sp`가 되었고, 컨트롤러를 못 찾아 아무 응답도 없이 흰 화면이 나왔습니다.

**4) 해결**
Redirect URI를 `http://서버IP:8080/kakaoCallback.sp`로 수정하고, 카카오/네이버 콘솔도 같은 주소로 변경했습니다.

**5) 도메인 접속 시 다시 실패**
IP로는 동작했지만 도메인으로 접속하면 다시 실패했습니다. DNS는 정상이었습니다.
OAuth는 아래 세 가지가 **완전히 같아야** 동작합니다.

- 지금 접속한 주소 (스킴 + 도메인 + 포트)
- 코드의 `redirect_uri`
- 개발자 콘솔에 등록한 주소

Redirect URI를 최종 도메인(`https://leehankyoung-semi-project.site/...Callback.sp`) 기준으로 맞추고 콘솔도 동일하게 수정한 뒤 재배포해 해결했습니다.

**정리**
환경(로컬/운영)마다 달라지는 값(Context Path, 도메인)을 코드에 하드코딩해서 생긴 문제입니다.
Redirect URI는 설정 파일로 분리하거나 요청 정보로 만들면 환경이 바뀌어도 코드를 고칠 필요가 없습니다.
이후 `secret.properties`의 `naver.redirect-uri`, `kakao.redirect-uri`로 분리했습니다.

```java
// 예: 요청 정보로 만들기 (Nginx의 X-Forwarded-Proto 를 고려해야 함)
String base = request.getScheme() + "://" + request.getServerName() + request.getContextPath();
String redirectURI = base + "/kakaoCallback.sp";
```

## 14. 처음부터 다시 한다면 (권장 순서)

이번에는 웹 배포 후 DB를 붙이는 2단계로 했지만, 한 번에 하려면 DB 설정을 WAR 배포 전에 끝내는 게 효율적입니다.

```text
1. 서버 생성 (Vultr) → apt update
2. 방화벽: 22 허용 후 enable
3. Docker 설치 → Oracle XE 컨테이너 실행 (127.0.0.1 바인딩)
4. DB 유저 생성 + .sql 임포트 + 테이블 수 검증
5. Tomcat 설치 + ojdbc 드라이버를 tomcat/lib 에 배치
6. context.xml DataSource 설정
7. ROOT.war 업로드 → Tomcat 시작
8. 도메인 DNS 설정
9. Nginx 리버스 프록시 → 80 허용
10. Certbot HTTPS → 443 허용
11. OAuth Redirect URI 를 최종 도메인으로 맞추고 콘솔 등록
12. 8080 닫기
```

## 15. 보완점 (보안)

배포 당시에는 동작하게 만드는 데 집중했고, 정리하면서 아래 문제를 확인했습니다.

| 문제 | 위험 | 개선 |
|---|---|---|
| `docker run -p 1521:1521` | Docker는 ufw를 거치지 않고 iptables에 직접 규칙을 추가하기 때문에, ufw에서 1521을 안 열어도 **DB가 인터넷에 노출**됨 | `-p 127.0.0.1:1521:1521`로 서버 내부에서만 접속 가능하게 |
| Oracle 비밀번호를 기본값(`oracle`)으로 사용 | 위와 겹치면 외부에서 바로 DB 접속 가능 | 강한 비밀번호로 변경 |
| Nginx 적용 후에도 8080 열림 | `http://IP:8080`으로 HTTPS와 Nginx를 우회해 직접 접속 가능 | `ufw delete allow 8080`, Tomcat Connector에 `address="127.0.0.1"` |
| DB 유저에 `GRANT ALL PRIVILEGES` | 앱 계정 탈취 시 DB 전체 장악 | `CONNECT, RESOURCE`만 부여 |
| root 계정 + 비밀번호로 SSH 접속, Tomcat도 root로 실행 | 서버 탈취 시 피해 범위가 전체 | 일반 사용자 + SSH 키 인증, Tomcat 전용 계정으로 실행 |
| OAuth Redirect URI, API 키 하드코딩 | 환경 바뀔 때마다 코드 수정 + 재배포 (13-4), 공개 저장소에 키 노출 | **해결함**: `secret.properties`(커밋 제외)로 분리 |

## 16. 비용

- Vultr 가입 시 제공된 약 $200 크레딧으로 운영
- 2026-04-23 ~ 2026-05-13 실제 누적 비용: 약 $4.23
- 도메인(가비아): 1년 약 3,000원

소규모 개인 프로젝트라면 저비용 VPS도 충분히 합리적인 선택이었습니다.
