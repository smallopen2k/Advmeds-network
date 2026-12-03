#!/bin/bash
# 匯出 release AAR 到 ./release/
set -e
cd "$(dirname "$0")"

ARTIFACT_ID=$(grep "^LIBRARY_ARTIFACT_ID=" gradle.properties | cut -d'=' -f2)
VERSION=$(grep "^LIBRARY_VERSION_NAME=" gradle.properties | cut -d'=' -f2)

if [ -z "$ARTIFACT_ID" ] || [ -z "$VERSION" ]; then
    echo "❌ 無法從 gradle.properties 讀取 LIBRARY_ARTIFACT_ID 或 LIBRARY_VERSION_NAME"
    exit 1
fi

echo "📦 建置 ${ARTIFACT_ID} ${VERSION}，先跑單元測試..."
./gradlew :network:testReleaseUnitTest :network:copyAarToRoot

echo "✅ 產出：./release/${ARTIFACT_ID}-${VERSION}-release.aar"
echo "使用端：複製到 app/libs/，加入 implementation files('libs/${ARTIFACT_ID}-${VERSION}-release.aar')"
