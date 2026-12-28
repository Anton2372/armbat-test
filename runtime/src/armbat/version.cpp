#include "armbat/version.h"

#include "armbat/version_config.h"

namespace armbat {

const char* VersionString() {
    return ARMBAT_VERSION_NAME;
}

const char* BuildIdString() {
    return ARMBAT_BUILD_ID;
}

}  // namespace armbat
