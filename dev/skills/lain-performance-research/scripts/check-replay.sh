#!/usr/bin/env bash
# Run from the selected embedded compiler checkout, with a resolved classpath.
set -euo pipefail
: "${LAIN_CP:?Set LAIN_CP to the compiler classpath}"
s=$(cd "$(dirname "$0")" && pwd)
tmp=$(mktemp -d)
trap 'rm -rf "$tmp"' EXIT
run_replay() {
  java -Xmx4g -XX:ActiveProcessorCount=2 -cp "$LAIN_CP" clojure.main "$s/replay.clj" "$@"
}
a="$s/../fixtures/qualified.facts.edn"
b="$s/../fixtures/fusion.facts.edn"
run_replay "$a" "$b" >"$tmp/one"
run_replay "$a" "$b" >"$tmp/two"
cmp "$tmp/one" "$tmp/two"
cmp "$s/../fixtures/expected.edn" "$tmp/one"
sed 's/(domain x/(domain y/' "$b" >"$tmp/mismatch"
if run_replay "$a" "$tmp/mismatch" >"$tmp/out" 2>"$tmp/error"; then
  echo "Accepted mismatched workload" >&2
  exit 1
fi
grep -q 'Incompatible workload' "$tmp/error"
cat >"$tmp/repeated" <<'DATA'
{:schema 1 :boundary :productive-flat-gur-callbacks :revision "synthetic" :driver "synthetic"
 :driver-dirty false :dirty false :workload "branch probe" :java "21" :answer [[4]]
 :event-count 4 :events [[:compiler-2/closure 0 50] [:compiler-2/closure 0 50]
                         [:compiler-2/outputs 0 2] [:compiler-2/operator 1 4]]}
DATA
run_replay "$tmp/repeated" >"$tmp/decision"
grep -q 'inspect-repeated-closure-keys' "$tmp/decision"
grep -q ':total-bytes 106' "$tmp/decision"
echo 'Verified frozen replay, negative control, and repeated-key decision.'
