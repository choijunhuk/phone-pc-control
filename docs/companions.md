# 게임 스트리밍과 확장 화면 연결

기본 화면 조작과 별도로 고속 영상·오디오·게임 입력은 Sunshine/Moonlight 경로를 사용한다. 이 앱의 게임 스트리밍 메뉴는 설치된 Moonlight를 실행하는 연결 기능이며 스트리밍 엔진을 내장한 것은 아니다. 두 프로그램은 별도 설치·등록이 필요하다.

## 게임 플레이 설정

1. PC에 [Sunshine 공식 배포판](https://github.com/LizardByte/Sunshine/releases)을 설치한다. 최신 보안 수정이 반영된 버전을 사용한다.
2. Sunshine의 첫 실행 안내에서 관리 계정과 필요한 화면/오디오 권한을 설정한다. 이 앱은 Sunshine 비밀번호를 요구하거나 저장하지 않는다.
3. Android에 [Moonlight](https://play.google.com/store/apps/details?id=com.limelight)를 설치한다. 앱의 게임 스트리밍 메뉴는 설치 여부를 확인해 Moonlight 실행 또는 설치 페이지를 안내한다.
4. 같은 Wi-Fi에서 Moonlight에 PC를 추가한다. Sunshine의 [공식 등록 절차](https://docs.lizardbyte.dev/projects/sunshine/master/md_docs_2getting__started.html)에 따라 휴대폰 PIN을 PC에서 승인한다. 이 등록은 Phone PC Control 등록과 별개다.
5. Sunshine에 Desktop 또는 실행할 게임을 등록하고 Moonlight에서 선택한다. 처음에는 720p/60fps에서 시작해 실제 환경을 확인하고 해상도·비트레이트를 올린다. 성능 보장값이 아니다.
6. Moonlight의 [터치·키보드·게임패드 조작 안내](https://github.com/moonlight-stream/moonlight-docs/wiki/Setup-Guide)를 따른다. 일반 화면 조작은 Phone PC Control로 돌아와 사용할 수 있다.

Windows 게임패드 전달에는 Sunshine이 안내하는 별도 가상 입력 드라이버가 필요할 수 있다. macOS Sunshine은 공식 문서상 게임패드를 지원하지 않으므로 양 OS의 게임패드 지원을 동일하게 약속하지 않는다. macOS 오디오 캡처도 추가 구성이 필요할 수 있다. DRM/안티치트 게임은 개별 검증 대상이다.

## Mac 확장 모니터

1. [DeskPad 공식 프로젝트](https://github.com/Stengo/DeskPad)의 배포판을 설치한다. DeskPad는 가상 디스플레이를 생성하는 별도 앱이다.
2. DeskPad를 실행하고 macOS 디스플레이 설정에서 기존 화면과 미러링하지 않는 확장 배치로 설정한다.
3. Phone PC Control에서 PC 정보를 새로고침하거나 연결을 다시 하면 생성된 디스플레이를 목록에서 선택할 수 있다. 일반 데스크톱 작업은 이 경로를 사용한다.
4. 고속 영상이 필요하면 Sunshine의 [출력 디스플레이 설정](https://docs.lizardbyte.dev/projects/sunshine/master/md_docs_2configuration.html)의 `output_name`을 해당 디스플레이로 지정하고 Moonlight에서 연결한다. 적용 후 실제 출력 화면을 확인한다.
5. 종료 전 가상 화면에 있는 창을 기존 모니터로 옮기고 DeskPad를 종료한다.

DeskPad는 비공개 macOS API인 CGVirtualDisplay를 사용하므로 OS 업데이트 영향을 받을 수 있다. 이 프로젝트에서 가상 디스플레이 드라이버를 생성·배포한 것은 아니다. DeskPad → 호스트 화면 선택 또는 Sunshine → Moonlight 전체 경로의 실제 장치 검증은 별도로 기록한다.

## Windows 확장 모니터

1. [Virtual Display Driver 공식 프로젝트](https://github.com/VirtualDrivers/Virtual-Display-Driver)의 설치 안내와 지원 OS/아키텍처를 확인한다. 서명된 배포판을 사용한다.
2. 드라이버 설치는 Windows의 관리자 승인 절차를 거친다. 이 앱은 드라이버를 몰래 설치하거나 테스트 서명 모드를 켜지 않는다. 특히 ARM64에서 테스트 서명이 필요한 구성은 이 버전의 권장 경로에 포함하지 않는다.
3. Windows 디스플레이 설정에서 화면을 확장으로 지정하고 해상도·배치를 정한다.
4. Phone PC Control에서 PC 정보 새로고침/재연결 → 모니터 선택으로 해당 가상 화면을 선택한다. 게임용 고속 화면은 Sunshine의 `output_name`과 Moonlight로 설정한다.
5. 제거 전 창을 기존 모니터로 옮기고 공식 제거 절차를 따른다.

해당 드라이버 프로젝트는 GPU/칩셋 업데이트 뒤 검은 화면 가능성을 안내한다. 기존 실제 모니터를 유지한 채 시험하고, 설치 전 공식 복구·제거 안내를 확인한다.

## 외부 네트워크

초기 권장 경로는 [Tailscale](https://tailscale.com/kb/1017/install)을 Android와 PC에 설치하고 동일한 사설망에 연결하는 것이다. Phone PC Control과 Sunshine/Moonlight는 각각 별도 기기 인증을 유지한다. 사용 범위와 요금은 제공자의 현재 정책을 확인한다.

Phone PC Control 호스트는 첫 인증서 생성 때 현재 인터페이스의 IP를 SAN에 넣는다. 따라서 사설망 설치·연결 후 호스트를 처음 실행하는 순서가 편하다. 이미 만든 인증서에 새 주소가 없다면 PC에 표시된 인증서 재설정 기능/호스트 자격정보 초기화 절차와 재등록이 필요하다. 기존 지문 확인을 건너뛰지 않는다. 직접 인터넷 포트 공개나 자동 포트포워딩은 수행하지 않는다.

## 현재 증거와 남은 작업

구현된 부분은 동반 앱 실행/설치 안내와 호스트가 열거하는 모니터 선택이다. Sunshine/Moonlight 스트림, 가상 디스플레이 생성, 게임패드, 외부 사설망 연결은 별도 제품이 제공하는 기능이며 이 프로젝트의 실제 장치 검증은 아직 NOT_RUN이다. 향후 통합은 라이선스 검토·성능 측정·OS별 수락 검증을 거쳐 진행한다.
