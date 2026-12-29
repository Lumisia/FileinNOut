---
name: FileInNOut
description: "파일부터 대화까지, 한곳에. 구름과 파란 노트가 이어 주는 한국어 협업 공간."
colors:
  primary: "#115dd9"
  primary-hover: "#074da9"
  ink: "#102d53"
  headline: "#102e56"
  muted: "#3c5b7d"
  focus: "#004cad"
  sky-top: "#d7eeff"
  sky: "#b6deff"
  sky-low: "#b9dfff"
  haze: "#e9f6ff"
  canvas: "#f9fcff"
  paper: "#ffffff"
typography:
  display:
    fontFamily: "Pretendard"
    fontSize: "clamp(40px, min(5.5vw, 8.6svh), 89px)"
    fontWeight: 820
    lineHeight: 1.19
    letterSpacing: "-0.04em"
  heading:
    fontFamily: "Pretendard"
    fontSize: "clamp(34px, 3.38vw, 53px)"
    fontWeight: 770
    lineHeight: 1.24
    letterSpacing: "-0.038em"
  brand:
    fontFamily: "Pretendard"
    fontSize: "26px"
    fontWeight: 830
    letterSpacing: "-0.037em"
  action:
    fontFamily: "Pretendard"
    fontSize: "16px"
    fontWeight: 670
    lineHeight: 1.3
    letterSpacing: "-0.018em"
rounded:
  focus: "8px"
  panel: "16px"
  pill: "100px"
spacing:
  inline: "10px"
  control: "12px"
  inset: "22px"
  panel: "32px"
components:
  button-primary:
    backgroundColor: "{colors.primary}"
    textColor: "{colors.paper}"
    rounded: "{rounded.pill}"
    typography: "{typography.action}"
    padding: "12px 22px"
  button-primary-hover:
    backgroundColor: "{colors.primary-hover}"
    textColor: "{colors.paper}"
  brand-link:
    textColor: "{colors.ink}"
    typography: "{typography.brand}"
  navigation:
    textColor: "{colors.ink}"
    padding: "12px 0"
  example:
    backgroundColor: "{colors.paper}"
    textColor: "{colors.ink}"
    rounded: "{rounded.panel}"
    padding: "32px 30px"
  sky-scene:
    backgroundColor: "{colors.sky}"
    textColor: "{colors.headline}"
---

# Design System: FileInNOut

## Overview

**Creative North Star: "파란 노트를 든 구름이 안내하는 협업 공간"**

소개 화면의 주인공은 작은 두 눈과 파란 노트가 있는 흰 구름이다. 구름 주위의 노란 폴더, 연필, 말풍선, 초록 체크는 팀이 파일을 올리고 함께 편집한 뒤 대화로 확인하는 과정을 보여 준다.

소개에서 계정 화면으로 넘어가도 하늘과 글자의 색, 마스코트의 표정은 이어진다. 입력이 시작되면 필드 이름과 다음 행동을 먼저 읽을 수 있게 장식과 작업 영역을 분리한다.

**Key Characteristics:**

- 맑은 하늘과 겹겹의 흰 구름, 짙은 남색 한글
- 표정은 두 눈으로, 깊이는 부드러운 음영으로 표현한 마스코트
- 한 번에 하나의 주요 행동을 가리키는 파란 버튼

## Colors

하늘은 178° 방향으로 sky-top 0%, sky 44%, sky-low 61%, haze 91%, canvas 100%를 잇는다. 이 배경 위에는 headline과 ink를 쓴다. 흰색은 구름, 점선, 반짝임에 사용한다. 흰 작업면의 보조 설명은 muted를 사용한다.

주요 버튼은 primary와 paper를 짝지어 쓰고, 마우스를 올리면 primary-hover로 바꾼다. 키보드 포커스에는 3px의 focus 외곽선을 둔다. 외부 로그인 제공자의 식별 색과 오류 색을 장식에 가져오지 않는다.

## Typography

Pretendard 가변 글꼴을 사용하고 Apple SD Gothic Neo, Malgun Gothic, sans-serif 순으로 대체한다. 소개의 첫 문구는 display, 기능 제목과 계정 화면의 작업명은 heading에 맞춘다. 좁은 화면에서는 제목을 29~40px로 줄인다. 본문은 한글 어절을 보존하고, 이메일처럼 긴 값만 중간에서 줄을 바꾼다.

제품명은 항상 FileInNOut으로 적는다. 버튼은 ‘로그인’, ‘회원가입’, ‘데모 체험하기’처럼 결과를 예측할 수 있게 쓴다. 오류에는 바로 시도할 수 있는 행동을 존댓말로 안내한다.

## Layout

소개 헤더는 화면 너비의 89%, 최대 1280px를 쓰고 왼쪽에 브랜드, 중앙에 기능 탐색, 오른쪽에 데모 진입점을 둔다. 본문은 가운데 세로선을 따라 오른쪽부터 좌우로 교차한다. 760px 이하에서는 선을 왼쪽에 곧게 두고 마지막 마스코트까지 진행 표시를 채운다.

계정 화면은 한 열로 읽는 폼과 하늘 장면을 나란히 놓는다. 작은 화면에서는 하늘을 낮은 상단 영역으로 줄이고 필드와 버튼은 가로 공간을 충분히 쓴다. 화면 높이가 낮거나 키보드가 열려도 문서 자체를 스크롤해 마지막 행동까지 닿을 수 있어야 한다.

파일 홈, 문서 편집기와 팀 채팅에서는 검색과 작업에 쓸 공간을 우선한다. 왼쪽 메뉴와 오른쪽 팀 채팅은 각 가장자리로 260ms 동안 열리고 닫힌다. 안쪽 글줄의 폭은 유지하고 PC에서는 파일 영역이 남은 너비를 쓴다. 작은 화면에서는 패널을 본문 위에 띄운다. 닫히는 도중에도 방향을 바꿀 수 있으며, 기기의 움직임 줄이기 설정이 켜져 있으면 즉시 전환한다.

## Elevation & Depth

색이 번지는 그림자는 공중에 떠 있는 사물에 둔다. 소개의 아이콘에는 0 13px 12px #2877bf28, 시연 예시에는 0 19px 60px #20202012와 0 5px 15px #20202008을 겹친다. 폼의 그룹은 여백과 정렬로 구분한다.

## Shapes

마스코트의 크고 작은 구름 봉우리, 납작한 밑면, 오른손에 살짝 기울어진 파란 노트를 유지한다. 배경은 투명하다. 흰 점선은 둥근 끝과 6 9 간격을 쓴다. 기본 행동은 양끝이 둥근 버튼, 예시는 모서리 16px의 흰 면으로 표현한다.

## Components

- **브랜드 링크** — 투명 구름과 제품명을 10px 간격으로 묶고 소개 처음으로 연결한다.
- **마스코트** — 커서 방향에 따라 시선과 몸을 조금 돌린다. 움직임 줄이기 설정과 WebGL 미지원 환경에서는 정면 모습으로도 알아볼 수 있어야 한다.
- **기능 아이콘** — 소개 화면의 폴더는 파일을 받고, 연필은 글을 쓰며, 말풍선은 알림을 띄우고, 체크는 획이 그려진다. 장식만 있는 화면에서는 탐색 순서에 넣지 않는다.
- **입력 필드** — 라벨을 항상 보이게 둔다. 입력 조건과 오류를 해당 필드에 연결하고 비밀번호 표시 버튼의 현재 상태를 전달한다.
- **제출과 데모** — 전송 중 중복 실행을 막는다. 데모 계정 선택과 실제 로그인은 각각의 동작을 구분해 안내한다.

## Do's and Don'ts

### Do:

- **Do** 구름과 텍스트가 겹치지 않게 작은 화면에서도 시선을 확인한다.
- **Do** 키보드 포커스, 입력 오류, 전송 중, 완료 상태를 함께 설계한다.
- **Do** 데모 권한과 실제로 사용할 수 있는 기능을 정확하게 설명한다.
- **Do** 파일이 없는 홈에서는 PC와 모바일 모두 폴더, 안내 문구와 업로드 버튼을 페이지 위에 바로 놓는다. 이 영역은 배경과 테두리가 없는 투명한 상태로 유지한다. 저장용량 요약에는 밝은 화면에서 #FFFFFF, 어두운 화면에서 #12243B 단색을 쓴다.

### Don't:

- **Don't** 구름에 입이나 팔다리를 덧붙이거나 파란 정사각형 배경을 씌우지 않는다.
- **Don't** 폼 위에 장식을 띄우거나 색상만으로 오류를 알리지 않는다.
- **Don't** 지원하지 않는 로그인이나 복구 수단을 사용할 수 있는 것처럼 표시하지 않는다.
