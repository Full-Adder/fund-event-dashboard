#!/usr/bin/env bash
set -euo pipefail
ROOT="$(cd "$(dirname "$0")/../.." && pwd)"
cd "$ROOT"
if [ -f .local/env.sh ]; then
  # shellcheck disable=SC1091
  source .local/env.sh
fi
export JAVA_HOME="${JAVA_HOME:-/Library/Java/JavaVirtualMachines/jdk-21.jdk/Contents/Home}"
export PATH="$JAVA_HOME/bin:$PATH"
export SPRING_DATASOURCE_URL="${FUND_TEST_DB_URL:-jdbc:mysql://127.0.0.1:3306/fund_dashboard_test?useUnicode=true&characterEncoding=utf8&serverTimezone=Asia/Shanghai&useSSL=false&allowPublicKeyRetrieval=true&rewriteBatchedStatements=true}"
cd backend
mvn -q test "$@"
