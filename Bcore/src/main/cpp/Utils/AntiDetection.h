#ifndef BLACKBOX_ANTI_DETECTION_H
#define BLACKBOX_ANTI_DETECTION_H

namespace AntiDetection {

void setEnabled(bool enabled) noexcept;
bool isEnabled() noexcept;
bool shouldBlockPath(const char *path) noexcept;

} // namespace AntiDetection

#endif // BLACKBOX_ANTI_DETECTION_H
