# Market Monitor 1.1 — 개인용 Android 금융 모니터

기존 5개 Python 스크립트의 6개 분석 기능을 통합한 Android 앱 + Python API 서버입니다. 주문/자동매매 기능은 없습니다. 매수·매도·중립은 사용자가 선택한 규칙의 상태이며 실제 투자 판단을 대신하지 않습니다.

## 1. 무엇이 들어 있나요?

- 관심 종목: 티커를 직접 추가/삭제 (예: AAPL, MSFT, NVDA, 005930.KS, ^GSPC, EURUSD=X, ETH-USD). Yahoo Finance에서 지원하는 종목/통화 표기 사용. 최대 50개. 이름은 선택 사항.
- 기존 설정: GC=F 18/18개월, SI=F 8/10개월, SPY 12/12개월, BTC-USD Donchian 50/65일, TSLA Donchian 15/300일, 금 김치 프리미엄.
- 새 종목 기본 활성 전략 SMA/RSI/MACD. 각 종목의 상세 화면에서 여섯 전략을 선택, 활성/비활성 및 파라미터 수정.
- 모든 전략의 결과 및 종합 매수/매도/중립 표시, 확정 봉 날짜, 원래 신호와 데이터 오류 구분.
- 가격 알림: 동일 종목에 여러 조건 등록, 이상/이하, 일회/재돌파 반복, 활성화/삭제. 현재 값이 이미 조건을 만족하면 다음 유효 관측에서 발동. 같은 관측 시각의 중복 발동 차단.
- 시세 및 120개 확정 일봉 캔들 차트, 시세 시각과 출처/단위 표시.
- 일간/월간 요약, 전략 상태 전환 이벤트, 알림 이력(최근 1,000건).
- 푸시 알림: Firebase FCM 선택 사항. 설정하지 않으면 Android WorkManager 동기화로 로컬 알림(최소 15분, OS 제한으로 더 늦을 수 있음). 앱에서 알림 기록은 서버에 저장.
- 인증 토큰으로 보호한 개인용 API. HTTPS만 허용. 실제 계좌/주문 기능 없음.

## 2. 설치 순서

**두 구성 요소가 필요합니다. APK만 설치하면 실제 가격이 나타나지 않습니다.** Android 앱을 빌드하고 Python 서버를 계속 실행해야 합니다. 서버가 중지되면 알림도 중지됩니다. 클라우드 서버를 이용하면 개인 PC를 끌 수 있습니다.

### A. GitHub에서 APK 만들기 (Android Studio 불필요)

1. 압축을 풀면 나오는 **내용 전체**(`.github`, `android`, `backend`, `README.md` 등)를 저장소의 루트에 올립니다. 숨김 폴더 `.github`와 `.gitignore`도 포함해야 합니다.
2. 기본 브랜치(main)에 올리면 **Build Android APK**가 자동 실행됩니다. Actions → Build Android APK → Run workflow로 수동 실행도 가능합니다.
3. 성공하면 저장소의 **Releases**에 `MarketMonitor.apk`가 등록됩니다. 최신 APK 주소는 항상 `https://github.com/사용자명/저장소명/releases/latest/download/MarketMonitor.apk`입니다.
4. Releases 등록이 403으로 실패하면 Settings → Actions → General → Workflow permissions를 확인하세요.
5. Android 8 이상 스마트폰에서 APK 설치(출처를 신뢰하는 경우에만 해당 설치 앱의 출처 제한 해제). 알림 권한 허용.
6. 앱의 설정에서 아래 B에서 마련한 HTTPS 서버 주소와 APP_TOKEN 입력 후 저장 및 연결.

#### 업데이트용 고정 서명 키 (권장, 최초 1회)

키가 없으면 빌드마다 서명이 달라져 기존 앱 위에 설치되지 않을 수 있습니다. 저장소 Settings → Secrets and variables → Actions → New repository secret에서 두 개를 등록하세요.

- `SIGNING_KEYSTORE_BASE64`: PKCS12 키 파일을 base64로 바꾼 문자열 (키 별칭은 `marketmonitor`)
- `SIGNING_PASSWORD`: 키 비밀번호

키와 비밀번호는 저장소에 올리지 말고 따로 백업하세요. 키를 처음 적용할 때는 기존 앱을 한 번 삭제해야 합니다.

### B. Python 서버 실행

필요: Python 3.12 권장. 예시 Windows PowerShell:

```powershell
cd MarketMonitor\backend
py -3.12 -m venv .venv
.\.venv\Scripts\python.exe -m pip install -r requirements.txt
Copy-Item .env.example .env
.\.venv\Scripts\python.exe -c "import secrets; print(secrets.token_urlsafe(32))"
notepad .env
.\.venv\Scripts\python.exe -m uvicorn main:app --host 127.0.0.1 --port 8000 --workers 1 --env-file .env
```

출력된 임의 토큰을 `.env`의 APP_TOKEN에 넣습니다. 절대로 GitHub에 올리지 마세요. 사용자의 Android 앱은 HTTPS만 지원하므로, 서버에 HTTPS 도메인/리버스 프록시(예: Caddy, 인증 가능한 관리형 HTTPS 호스팅)를 설정해야 합니다. 일반 HTTP, localhost, 개인 PC의 IP만 입력하면 연결되지 않습니다. 개인 PC로 운영하려면 항상 실행하고 방화벽 및 HTTPS를 안전하게 구성하세요. 클라우드 운영 시에도 1개 worker/1개 인스턴스, 영속 디스크 및 HTTPS가 필요합니다.

Docker 예시:
```sh
cd backend
docker build -t market-monitor .
docker run -d --name market-monitor --env-file .env -v marketdata:/data -p 127.0.0.1:8000:8000 market-monitor
```
공개 인터넷에서 8000 포트를 직접 노출하지 마세요. 리버스 프록시로만 HTTPS 연결하세요. KRX 수집 옵션 사용 시 Chrome 및 ChromeDriver가 있는 호스트가 필요합니다. 기본 Docker 이미지에는 Chrome이 없습니다.

API는 모두 헤더 `Authorization: Bearer <APP_TOKEN>`을 사용합니다.
`GET /snapshot`으로 전체 상태 확인. 서버 로그에서 실패 확인. 서버는 개인 한 명을 전제로 하며 다중 사용자 격리/회원가입은 구현하지 않았습니다. 앱의 토큰은 OS 앱 전용 저장소에 저장(기기 탈취에 대한 하드웨어 암호화 보장은 없음), 앱 백업은 비활성화됩니다.

### C. 실제 푸시 알림 설정 (선택, 권장)

1. Firebase Console에서 본인의 프로젝트 생성 → Android 앱 등록, package name: `com.marketmonitor.app`.
2. google-services.json 다운로드. 로컬 빌드 시 `android/app/google-services.json`에 두거나, GitHub Settings → Secrets and variables → Actions → New repository secret 이름 `FIREBASE_GOOGLE_SERVICES_JSON`에 파일 전체 내용을 저장 후 APK 재빌드. Firebase 구성 없는 빌드도 가능하지만 FCM은 비활성.
3. Firebase 프로젝트의 서버용 서비스 계정 자격 증명은 안전한 서버에만 저장. `.env`의 GOOGLE_APPLICATION_CREDENTIALS에 해당 파일 절대 경로 지정. Android 앱/저장소/ZIP에는 넣지 마세요.
4. 서버 재시작 후 앱 연결, 알림 허용. 설정에서 푸시 설정 및 기기 등록 여부 확인.
5. 푸시는 발생 시도 방식이며 네트워크, OS 설정 및 FCM에 따라 지연/실패 가능. 앱 알림 기록은 별도 조회 가능. FCM을 설정하지 않은 경우 WorkManager로 처리하며 첫 연결 이전 기록은 소급 발송하지 않음.

## 3. 시장 데이터와 전략 정의

| 전략 | 매수 | 매도 | 중립 |
|---|---|---|---|
| 월간 모멘텀 | 매수 기간 전 종가보다 상승 | 매도 기간 전 종가보다 하락 | 그 외 |
| Donchian | 이전 N일 최고가 초과 | 이전 M일 최저가 미만 | 채널 내부 |
| SMA | 단기 SMA > 장기 SMA | 단기 SMA < 장기 SMA | 동일 |
| RSI | RSI ≤ 과매도 기준 | RSI ≥ 과매수 기준 | 그 외 |
| MACD | MACD > Signal | MACD < Signal | 동일 |
| Bollinger | 종가 < 하단 밴드 | 종가 > 상단 밴드 | 그 외 |

- 월간 모멘텀은 조정 종가(가능할 때)를 사용하고 현재 월은 제외. 월초 첫 계산은 직전 확정 월을 사용합니다. 금 원본 코드의 18개월 0% 이하 조건은 UI의 중립 구현을 위해 0%를 중립으로 구분. 비대칭 모멘텀에서 두 조건 충족 시 원본처럼 매도 우선.
- Donchian 현재 봉 제외. SMA/MACD는 현재 추세 상태, RSI/Bollinger는 역추세 조건이며 신호가 보유 상태를 뜻하지는 않습니다.
- 합산은 활성화한 유효 전략 투표의 단순 과반수. 데이터 부족은 집계에서 제외, 유효 항목 없음은 미확인. 지표는 서로 상관되어 있으므로 확률/신뢰도/기대수익으로 해석하지 마세요.
- 일봉은 원칙적으로 거래소 시간대의 당일 봉을 제외하는 보수적 방식입니다. 장 마감 직후에도 다음 거래소 날짜까지 신호 확정이 지연될 수 있습니다. 월봉도 확정 월만 사용합니다.
- Yahoo Finance(yfinance) 5분봉 조회는 실시간 보장 없음. 조회 실패 시 직전 확정 일봉을 화면에 표시하되 해당 시세로 가격 알림 발동 안 함. 20분 이상 오래된 시세는 가격 알림에서 제외(서버 설정 변경 가능). 조회 간 발생한 단기 가격 돌파는 놓칠 수 있음. 50개까지 등록할 수 있지만 호출 제한 및 순차 수집 지연이 증가합니다.
- 금 현물 XAUUSD=X와 은 현물 XAGUSD=X는 Yahoo에서 지역/종목별 제공이 불안정할 수 있습니다. 선물 GC=F, SI=F와 다릅니다. 선택적으로 Twelve Data API 키를 `.env`의 TWELVE_DATA_API_KEY에 설정하면 두 현물 종목을 해당 공급자에서 조회합니다. 이용 권한·상품 지원·호출 한도를 확인해야 하며 데이터가 없으면 오류로 표시합니다. 백엔드는 현물과 선물 간 자동 대체를 하지 않습니다.
- KRX 김치 프리미엄은 사용자 기존 Python의 Selenium 출처를 옵션으로 유지: `ENABLE_KRX_PREMIUM=1`로 설정, Chrome/ChromeDriver 설치, 출처 접근 허용 여부 확인. 페이지 변경 시 파싱 실패 가능. 원래 표시 데이터의 갱신일시와 시간대를 확인한 뒤 KRX_SOURCE_TZ 지정. 시간대 미설정/시간 파싱 실패 시 수치 조회 가능하지만 가격 알람 비활성. 데이터 및 사이트 이용 조건 확인 필요.
- 월간 리포트는 매월 첫 보고 시간 이후 해당 월 최초 실행, 일간 리포트는 해당 날짜 최초 실행. 기본 시간대 America/Chicago, 시간 08시(앱에서 수정 가능). REPORT_TZ를 Asia/Seoul 등으로 설정 가능.
- 원본 이메일 주소/키는 포함하지 않았습니다. 기존 코드에 키 기본값이 노출되어 있으므로 실제 사용 중이면 폐기/재발급 권장.

## 4. 프로젝트 파일 구조

```
MarketMonitor/
  .github/workflows/android.yml    APK 자동 빌드 및 Releases
  android/                        Android Java + Gradle 프로젝트
  backend/
    main.py                       API / 스케줄러 / SQLite / 알림
    strategies.py                 독립 전략 엔진
    market.py                     데이터 소스
    tests/test_core.py             단위/API 테스트
    requirements.txt
    .env.example
    Dockerfile
  README.md
```

## 1.1 변경 사항

- 빌드: Artifact 저장공간 한도 초과로 실패하던 업로드 단계를 제거하고 Releases에만 등록. 액션을 Node 24 버전으로 갱신. 고정 서명 키와 자동 버전 번호 지원.
- 앱: 자동 새로고침 시 설정 입력값과 스크롤 위치 유지, 뒤로 가기로 시세 화면 이동, 서버 연결 전 보고서 설정 저장 차단.
- 서버: 첫 수집을 전략 전환으로 알리던 문제 수정, 등락률을 시세 전날 종가 기준으로 계산, 예시 토큰 사용 차단, API 문서 페이지 비공개, 만료된 푸시 기기 정리, DB 연결 정리.

## 5. 개발 및 확인

Android Studio에서 android 폴더 열기 또는 Gradle 8.9 + JDK 17 + Android SDK 35 환경에서 `gradle -p android assembleDebug`.
백엔드 테스트: `cd backend` → `python -m unittest discover -s tests -v`.

백엔드 테스트 13개 통과. 실기기 실행, 실제 금융 데이터 통신, FCM 및 KRX 연동은 검증되지 않았습니다. 실제 사용 전 GitHub Actions 빌드, 서버 연결, 각 종목 시세와 알림 테스트를 진행하세요. ZIP에는 API 키 및 개인 사용자 이메일이 없습니다.
