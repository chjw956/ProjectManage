#!/usr/bin/env bash
# =============================================================================
# 배포 묶음 만들기 (docs/ops/deploy.md §3)
#   scripts/build-release.sh
# 결과: release/projtrack-<버전>-<커밋>.tar.gz
#   app/projtrack.jar, web/(화면), deploy/(설정 예시), docs/deploy.md, VERSION, SHA256SUMS
#
# 테스트를 건너뛰지 않는다. 백엔드 테스트에 Docker(Testcontainers)가 필요하다.
# 커밋되지 않은 변경이 있으면 멈춘다 (ALLOW_DIRTY=1 이면 계속, 묶음 이름에 -dirty).
# =============================================================================
set -euo pipefail

ROOT="$(cd "$(dirname "$0")/.." && pwd)"
cd "$ROOT"

VERSION="$(sed -n 's:^\t<version>\(.*\)</version>$:\1:p' backend/pom.xml | head -1)"
[ -n "$VERSION" ] || { echo "backend/pom.xml에서 버전을 읽지 못했습니다" >&2; exit 1; }
COMMIT="$(git rev-parse --short HEAD)"
if [ -n "$(git status --porcelain)" ]; then
  if [ "${ALLOW_DIRTY:-0}" != "1" ]; then
    echo "커밋되지 않은 변경이 있습니다. 커밋한 뒤 다시 실행하세요 (시험용: ALLOW_DIRTY=1)" >&2
    exit 1
  fi
  COMMIT="${COMMIT}-dirty"
fi
NAME="projtrack-${VERSION}-${COMMIT}"
OUT="release/${NAME}"

echo "== ${NAME}"

echo "== 백엔드: 테스트 + 패키지"
(cd backend && ./mvnw -q clean package)
JAR="backend/target/projtrack-${VERSION}.jar"
[ -f "$JAR" ] || { echo "jar가 없습니다: $JAR" >&2; exit 1; }

echo "== 화면: 설치 + lint + typecheck + 테스트 + 빌드"
# --legacy-peer-deps: @testing-library/jest-dom 8의 선택 peer(vitest 5)와 프로젝트의 vitest 4가 맞지 않는다.
# 테스트는 vitest 4로 통과한다. 둘 중 하나를 올리면 이 옵션을 뺀다
(cd frontend && npm ci --no-audit --no-fund --legacy-peer-deps && npm run lint && npm run typecheck && npm test && npm run build)

echo "== 묶기"
rm -rf "$OUT"
mkdir -p "$OUT/app" "$OUT/web" "$OUT/docs"
cp "$JAR" "$OUT/app/projtrack.jar"
cp -R frontend/dist/. "$OUT/web/"
cp -R deploy "$OUT/deploy"
cp docs/ops/deploy.md "$OUT/docs/deploy.md"
{
  echo "version=${VERSION}"
  echo "commit=${COMMIT}"
  echo "built=$(date '+%Y-%m-%dT%H:%M:%S%z')"
  echo "migrations=$(ls backend/src/main/resources/db/migration | sed -n 's/^\(V[0-9]*\)__.*/\1/p' | sort -V | tail -1)"
} > "$OUT/VERSION"
(cd "$OUT" && find . -type f ! -name SHA256SUMS -print0 | sort -z | xargs -0 shasum -a 256 > SHA256SUMS)
tar -C release -czf "release/${NAME}.tar.gz" "$NAME"
rm -rf "$OUT"

echo "== 완료: release/${NAME}.tar.gz"
cat <<MSG
   마지막 마이그레이션: $(ls backend/src/main/resources/db/migration | sed -n 's/^\(V[0-9]*\)__.*/\1/p' | sort -V | tail -1)
   이전 배포보다 마이그레이션이 늘었으면 배포 전 백업이 롤백 수단이다 (docs/ops/deploy.md §5)
MSG
