#pragma once

namespace armbat {

// The vertical sync interval the container forces on every guest
// eglSwapInterval call. A negative value (the default) leaves the guest's own
// request untouched; 0 asks the display not to wait and 1 asks it to.
//
// The guest reaches eglSwapInterval through this container on its way to the
// host driver, so the choice is enforced in one place whether the archive came
// from native code, a Java EGL wrapper or a renderer of its own.
void SetForcedSwapInterval(int interval);

// The value SetForcedSwapInterval last installed; negative means "unchanged".
int ForcedSwapInterval();

}  // namespace armbat
