# AutoFlow 개발 이관

## 먼저 확인할 사항

- 공개 기준 저장소는 [GodBM/AutoFlow-Android](https://github.com/GodBM/AutoFlow-Android)입니다. 첫 공개 태그는 [v0.19.0](https://github.com/GodBM/AutoFlow-Android/releases/tag/v0.19.0)입니다. 이전 비공개 개발 이력은 포함하지 않습니다.
- 앱은 기기 내부에서 동작하는 한국어 단축어 편집기입니다. 설정 읽기, 변수, 조건, 실행, 복원과 예약이 독립적이어야 합니다. 킷은 일반 블록을 생성합니다. 특정 앱 이름이나 개인 SIM 구성을 실행 엔진에 넣지 않습니다.
- 패키지는 `kr.bbm.foldflow`로 유지합니다. 버전 0.19.0의 코드는 26입니다. 설치와 검증만 필요하면 [기기 작업 프롬프트](UPDATE_PROMPT.md)를 사용하세요.
- 개발 소스에는 휴대폰의 단축어, GitHub 자격 증명, 배포 키, ADB 신뢰 정보가 없습니다. 계정과 기기 승인은 그 컴퓨터에서 처리합니다.

## 다른 컴퓨터에서 시작하기

JDK 17, Android SDK Platform 35, Build Tools 35.0.0이 필요합니다. Android Studio SDK Manager에서 설치하고 `JAVA_HOME`, `ANDROID_HOME`을 지정합니다. Gradle Wrapper 8.10.2와 AGP 8.8.2를 사용합니다. 최초 동기화에는 인터넷이 필요합니다.

```sh
git clone https://github.com/GodBM/AutoFlow-Android.git
cd AutoFlow-Android
git status --short --branch
git log -1 --oneline
./gradlew --console=plain check assembleDebug assembleRelease
```

Windows PowerShell에서는 마지막 명령을 `.\gradlew.bat --console=plain check assembleDebug assembleRelease`로 실행합니다. SDK 없는 환경에서는 JDK와 zsh로 `./test.sh`를 실행할 수 있습니다. 실제 기기 설치에는 별도로 Platform Tools가 필요합니다.

| 경로 | 변경할 때 확인할 항목 |
|---|---|
| `src/main/java/kr/bbm/foldflow/MainActivity.java` | Android Views, Material 3 Expressive, 저장·취소, 좁은 화면과 넓은 화면 |
| `Kit.java`, `KitFile.java` | 일반 블록 생성, 초기 자동화 꺼짐, 기기별 대상 재선택, 8KB 이하의 허용된 JSON 필드 |
| `Workflow.java`, `Program.java`, `DeviceOption.java` | 블록 상한 64개, 분기별 타입, 역할별 한 번만 쓰기, 실행 경로 충돌 검사 |
| `ShortcutStore.java`, `RuleStore.java` | revision 5, 기존 ID와 직렬화 유지, 앱 실행 승인과 즐겨찾기, 위젯 및 타일 보존 |
| `SimRole.java`, `UsageTotals.java`, `SimAction.java`, `SimShellService.java` | 오래된 SET_SIM의 빈 두 번째 필드는 데이터, 통화 중 보류, 두 회선 확인, 부분 성공 시 추가 쓰기 차단 |
| `SmartMonitor.java`, `AppWatch.java`, `SettingHold.java` | 통계 재평가, 백그라운드 유지, 관찰된 마지막 앱의 종료 기록, 설정 복원 |
| `UpdatePolicy.java`, `ReleaseSource.java`, `UpdateJob.java` | 공개 릴리스, 고정 출처, SHA-256 및 배포 인증서 검증, 사용자 동의와 Android 승인 처리 |
| `tests/EngineTest.java` | Gradle의 domainTest와 test.sh가 공유하는 순수 JVM 회귀 테스트 |

## 릴리스와 서명

1. 새 기능에 맞춰 `versionCode`와 `versionName`을 모두 올립니다. 패치노트를 작성하고 README의 릴리스 링크, 버전, 설치 프롬프트와 검증 범위를 함께 갱신합니다.
2. 개발 빌드는 별도 테스트 기기에서 사용합니다. 기존 공식 앱은 배포 인증서가 같은 APK로만 업데이트합니다. 공개 저장소나 압축 파일에 키가 들어 있으면 배포를 멈춥니다.
3. 공식 서명은 기존 키가 있는 신뢰할 수 있는 환경에서 수행합니다. `FOLD_FLOW_SIGNING_DIR`은 저장소 밖의 기존 `release.p12`와 `passphrase`가 있는 디렉터리입니다. `./build.sh`는 키가 없으면 중단합니다. 키를 전달받지 않은 컴퓨터에서는 서명 전 빌드나 이미 서명된 공식 릴리스를 사용합니다.
4. 공식 인증서 SHA-256은 `a8d6b884b684ef2b8457517f17c67461f7d9f2d2d1d8428d92e32e5c123dfbae`입니다. 서명, 패키지와 새 버전 코드를 대조합니다. 임의의 키로 바꾸면 기존 앱과 업데이트 기능이 거부합니다.
5. 승인받은 경우에만 검증한 커밋에 `vX.Y.Z` 태그로 배포합니다. 파일명은 `AutoFlow-X.Y.Z.apk`, `AutoFlow-X.Y.Z.apk.sha256`입니다. 체크섬은 소문자 64자리와 파일명 한 줄입니다. GitHub의 asset digest와 대조하고, 베타는 prerelease로 표시합니다. 초안과 일반 커밋은 업데이트 대상에서 제외됩니다.
6. 앱 업데이트는 설치 중 프로세스가 다시 시작될 수 있습니다. 설정 복원이나 전환 검증 대기 중에는 보류합니다. 새 버전 테스트는 이전 공식 버전 → 더 높은 서명 빌드 순서로 진행합니다. 이전 빌드로 강제 설치하지 않습니다.

## 다음 실기기 검증

- [설치 점검표](UPDATE_PROMPT.md)로 보존·화면·읽기부터 확인합니다. 실제 기기가 없는 경우 모의 결과를 별도로 보고합니다.
- Android 17에서 기기별 전화와 문자 권한, 두 회선의 서비스 지원, 기본 회선과 제조사 동작을 확인합니다. 데이터 전용 회선은 전화·문자 시험에서 제외합니다. 통신이나 실제 설정 변경 직전에는 각각 승인을 받습니다.
- 설정 복원 시험은 일반 테스트 앱으로 시작합니다. 첫 진입, 홈 이동, 재진입, 앱 간 이동, 마지막 앱 종료, 설정 복원과 선택한 서비스 재연결을 각각 확인합니다. 결제나 인증 과정은 진행하지 않습니다.
- 앱 내 자동 설치는 승인된 기기와 차기 공식 서명 릴리스가 필요합니다. 거절·취소·네트워크 중단·서명 불일치·같은 버전·재부팅을 구분합니다. 시스템의 추가 승인 요구를 우회하지 않습니다.

## AI 개발 이관 프롬프트

```text
이 컴퓨터에서 GodBM/AutoFlow-Android 개발을 이어가 줘.
기존 작업 폴더가 있으면 git remote -v, git status, 최근 커밋과 로컬 변경부터 읽어.
없으면 https://github.com/GodBM/AutoFlow-Android.git 를 복제해.
README.md, docs/HANDOFF.md, CHANGELOG.md, build.gradle과 관련 테스트를 읽어.
비공개 저장소의 과거 이력이나 개인 설정을 공개 저장소에 병합하거나 올리지 마.

JDK 17, SDK 35, Build Tools 35.0.0과 Gradle Wrapper를 확인하고 먼저
check assembleDebug assembleRelease를 실행해서 기존 문제와 새 문제를 구분해.
내가 요청한 변경만 구현해. 단축어와 자동화의 ID, 이전 저장 형식, 연결된 위젯과
타일을 보존하고 킷은 편집 가능한 일반 블록으로 만들어. 새 자동화는 꺼진 상태로 저장해.
선택하지 않은 SIM 역할은 그대로 유지하고 불확실한 상태에서는 쓰기를 보류해.
기기와 외부 연결이 필요 없는 테스트를 먼저 추가하고 빌드, Lint, 회귀 결과를 보고해.
실기기 검증, 설치, 통신·디버깅 변경, 자동화 활성화, 외부 게시 승인은 구분해.
기존 서명 키나 암호가 없으면 임의 생성하지 말고 서명 전 빌드까지 진행해.
패치노트와 검증 범위를 갱신한 뒤 변경 파일·남은 위험·다음 점검을 한국어로 요약해.
```
