#pragma once

namespace armbat {

// The version the APK was built with. It comes from app/build.gradle.kts through
// a generated header, so the runtime never keeps a second copy of the number.
const char* VersionString();

// The build id of the APK, empty for a release build. It ties a log to the exact
// nightly it came from. It too comes from app/build.gradle.kts through the
// generated header.
const char* BuildIdString();

}  // namespace armbat
