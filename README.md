# organizing-photos-APP
사진 인물별·장소별 정리 + 사진첩(폴더) 만들기 어플

## 문서

- [기획서 초안](docs/PLANNING.md)

## 갤럭시 프로토타입 (Android)

핵심 흐름만 담은 첫 프로토타입입니다.

1. **사진 불러오기**: 휴대폰 사진을 읽고, 얼굴·위치·장면을 휴대폰 안에서 분석 (서버 전송 없음)
2. **인물별 보기**: 얼굴이 비슷한 사진끼리 묶음 → 이름 붙이기, 합치기, 잘못 들어간 사진 빼기
3. **장소별 보기**: 촬영 위치가 300m 안쪽인 사진끼리 묶고 동네 이름 자동 표시 → 이름 바꾸기, 합치기
4. **업무/사생활 필터**: 묶음 안에서 [전체 | 사생활 | 업무]로 거르기 (숨기기·잠금 없음)
5. **사진첩 만들기**: 고른 사진을 `Pictures/<이름>/` 폴더로 **이동** → 삼성 갤러리 앨범에 바로 보임
   - 다른 사진첩에 이미 있는 사진은 기본 **건너뛰기** (미리보기에서 "여기로 옮기기"로 바꿀 수 있음)
   - 사진첩 삭제 시 기본은 **원래 폴더(카메라 등)로 되돌리기**, 또는 사진까지 휴지통
6. **앱 안 업데이트**: 앱을 열면 새 버전을 확인하고, 받으면 바로 덮어 설치 (데이터 유지)

빠진 것: 지도 화면, 날짜별 타임라인, A컷 선별, 조건 조합(인물×장소×기간), 문서 OCR.

### 휴대폰에 설치하기

1. 갤럭시 휴대폰 브라우저에서 이 저장소의 **Releases** 페이지를 엽니다:
   https://github.com/snowblast7539/organizing-photos-APP/releases/latest
2. `organizing-photos-build-<번호>.apk` 를 눌러 내려받습니다.
3. 받은 파일을 열면 "출처를 알 수 없는 앱" 허용을 물어봅니다 → 브라우저(또는 내 파일)에 대해 **허용**.
4. **설치** → Play 프로텍트 경고가 나오면 "무시하고 설치"(개인 프로토타입이라 스토어 심사를 거치지 않았기 때문).
5. 앱을 열고 사진 접근을 허용하면 분석이 시작됩니다. 사진이 많으면 첫 분석에 시간이 걸립니다(충전 중 권장).

장소별 정리를 쓰려면 갤럭시 카메라 → 설정 → **위치 태그**가 켜져 있어야 합니다.

### 업데이트

- 코드가 바뀌어 GitHub에 올라가면 GitHub Actions가 자동으로 APK를 빌드해서 Releases에 `build-<번호>`로 올립니다.
- 앱을 열 때 새 번호가 있으면 "새 버전이 있어요" 창이 뜹니다 → [업데이트] → [설치].
  처음 한 번은 이 앱에 대해 "출처를 알 수 없는 앱 설치"를 허용하는 화면이 나옵니다.
- 설정 화면의 [업데이트 확인]으로 직접 확인할 수도 있습니다.

### 직접 빌드하기 (선택)

Android Studio로 이 폴더를 열고 실행하거나, JDK 17 + Android SDK가 있으면:

```
./gradlew assembleRelease
# 결과: app/build/outputs/apk/release/app-release.apk
```

### 서명 키 (주의)

덮어 설치(업데이트)가 되려면 모든 빌드가 같은 키로 서명돼야 합니다. 프로토타입이라 공개 저장소에
`signing/prototype.jks` 키를 넣어 두었습니다. 정식 배포 전에는 새 키를 만들어 저장소 Settings → Secrets에
`SIGNING_KEYSTORE_BASE64`, `SIGNING_STORE_PASSWORD`, `SIGNING_KEY_ALIAS`, `SIGNING_KEY_PASSWORD`로 넣고
`signing/prototype.jks`는 지우세요(키를 바꾸면 기존 앱을 한 번 지우고 다시 설치해야 합니다).

### 코드 구조

| 경로 | 내용 |
|---|---|
| `data/PhotoRepository.kt` | MediaStore로 사진 읽기, GPS 읽기, 폴더 이동/되돌리기 |
| `analysis/PhotoAnalyzer.kt` | ML Kit 얼굴 검출 + 장면 라벨, 업무/사생활 간이 점수 |
| `analysis/FaceEmbedder.kt` | 얼굴 → 특징 벡터 (간이 LBP 방식, 추후 얼굴 인식 모델로 교체) |
| `analysis/Clustering.kt` | 인물 묶기, 장소 묶기(300m) |
| `data/LocalStore.kt` | 분석 결과·이름·사진첩 기록 저장 (앱 내부 저장소) |
| `data/Updater.kt` | GitHub Releases에서 새 버전 확인·다운로드·설치 |
| `ui/` | Jetpack Compose 화면 (인물·장소·사진첩 탭, 상세, 사진첩 만들기, 설정) |
