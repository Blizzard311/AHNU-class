#!/usr/bin/env bash
# For a verified local package or the manually triggered workflow.
set -euo pipefail
cd "$(dirname "$0")/.."
repo=Blizzard311/AHNU-class
[[ "$GITHUB_REPOSITORY" == "$repo" && "$GITHUB_REF" == refs/heads/main ]]
[[ "$VERSION" =~ ^[0-9]{1,4}\.[0-9]{1,4}\.[0-9]{1,4}$ ]]
tag="v$VERSION"
notes="releases/$VERSION.md"
file=build/release/AHNU-class.apk
[[ -s "$notes" && -s "$file" ]]
# A local build directory may still contain the last successful release. No
# network writes until we know this APK belongs to this version and commit.
[[ "$(git rev-parse HEAD)" == "$GITHUB_SHA" ]]
bash tools/sign-release.sh --verify-signed "$file"
badging=$("$ANDROID_HOME/build-tools/34.0.0/aapt" dump badging "$file")
[[ "$badging" == *" versionName='$VERSION' "* ]]
unzip -p "$file" META-INF/version-control-info.textproto | grep -Fx "  revision: \"$GITHUB_SHA\"" >/dev/null
size=$(stat -c %s "$file")
[[ "$size" -le 104857600 ]]
digest="sha256:$(sha256sum "$file" | cut -d ' ' -f1)"
url="https://github.com/$repo/releases/download/$tag/AHNU-class.apk"
api="repos/$repo"
# Do not replace an existing public release or silently repoint an existing tag.
[[ "$(gh api "$api" --jq .visibility)" == public ]]
[[ "$(gh api "$api/commits/main" --jq .sha)" == "$GITHUB_SHA" ]]
refs=$(gh api "$api/git/matching-refs/tags/$tag")
jq -e --arg tag "refs/tags/$tag" --arg sha "$GITHUB_SHA" \
    'all(.[]; .ref != $tag or .object.sha == $sha)' <<< "$refs" >/dev/null
draft=$(gh api "$api/releases?per_page=100" | jq -c --arg tag "$tag" '.[]|select(.tag_name==$tag)')
if [[ -z "$draft" ]]; then
    draft=$(gh api --method POST "$api/releases" -f tag_name="$tag" -f target_commitish="$GITHUB_SHA" \
        -f name="AHNU-class $VERSION" -f body="$(cat "$notes")" -F draft=true -F prerelease=false)
fi
jq -e --arg sha "$GITHUB_SHA" --arg tag "$tag" \
    '.draft and (.prerelease|not) and .tag_name==$tag and .target_commitish==$sha' <<< "$draft" >/dev/null
id=$(jq -r .id <<< "$draft")
if jq -e '.assets|length==0' <<< "$draft" >/dev/null; then
    gh release upload "$tag" "$file" --repo "$repo"
fi
# A previous failed upload may have left a draft. Only reuse an identical artifact.
gh api "$api/releases/$id" | jq -e --arg digest "$digest" --argjson size "$size" \
    '.draft and (.assets|length==1) and (.assets[0] | .name=="AHNU-class.apk" and
        .state=="uploaded" and .size==$size and .digest==$digest)' >/dev/null
[[ "$(gh api "$api/commits/main" --jq .sha)" == "$GITHUB_SHA" ]]
gh api --method PATCH "$api/releases/$id" -F draft=false -f make_latest=true --jq .html_url
gh api "$api/releases/latest" | jq -e --arg tag "$tag" --arg digest "$digest" --arg url "$url" \
    '.tag_name==$tag and (.draft|not) and (.prerelease|not) and
        (.assets[0] | .browser_download_url==$url and .digest==$digest)' >/dev/null
printf '可在应用内获取 %s，%s\n' "$tag" "$digest"
