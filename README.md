# 메시지 릴레이 (Message Relay)

Android 기기에 수신된 SMS를 사용자가 만든 규칙에 따라 다른 전화번호 또는 HTTPS 웹훅으로 전달하는 독립 구현 앱입니다.

## 현재 기능

- SMS 수신 감지 및 여러 조각 메시지 병합
- 발신자/본문 키워드 필터
- SMS 또는 HTTPS JSON 웹훅 전달
- 규칙 활성화/비활성화와 전달 기록
- 앱 전체 작동 시작/중지
- 개인정보 및 사기 예방 안내

## 실행

1. Android Studio에서 이 폴더를 엽니다.
2. JDK 17과 Android SDK 35를 설치합니다.
3. 실제 SMS 기능이 있는 Android 기기를 연결합니다.
4. `app` 구성을 실행한 뒤 앱에서 SMS 권한을 허용합니다.

웹훅에는 `{ "sender": "...", "message": "...", "receivedAt": 123 }` 형태의 JSON이 POST됩니다.

## 주의

Google Play에서 SMS/통화 기록 권한은 제한 권한입니다. 공개 배포 시 앱이 허용된 핵심 사용 사례에 해당하는지 확인하고 Play Console 권한 선언 양식을 제출해야 합니다. 본인 소유 기기와 명시적으로 동의한 수신자에게만 사용하세요.

## 다른 PC에서 이어서 작업

GitHub에 푸시한 뒤 다른 PC에서 `git clone <저장소 URL>`을 실행하고 Android Studio로 폴더를 열면 됩니다. `local.properties`, 서명키, 비밀 토큰은 커밋하지 마세요.
