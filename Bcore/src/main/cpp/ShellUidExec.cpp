#include <cerrno>
#include <cstdio>
#include <grp.h>
#include <sys/types.h>
#include <unistd.h>

namespace {

constexpr uid_t kShellUid = 2000;
constexpr gid_t kShellGid = 2000;

// Standard Android adbd shell supplementary groups so app_process has loopback
// sockets (AID_INET), logging, and shell/graphics capabilities after dropping root.
constexpr gid_t kShellGroups[] = {
    2000, // AID_SHELL
    1004, // AID_INPUT
    1007, // AID_LOG
    1011, // AID_ADB
    1015, // AID_SDCARD_RW
    1028, // AID_SDCARD_R
    3001, // AID_NET_BT_ADMIN
    3002, // AID_NET_BT
    3003, // AID_INET
    3006, // AID_NET_BW_STATS
    3009, // AID_READPROC
    3011, // AID_UHID
};

} // namespace

int main(int argc, char *argv[]) {
    if (argc < 2 || argv[1] == nullptr || argv[1][0] == '\0') {
        std::fprintf(stderr, "ant_shell_exec: missing command\n");
        return 2;
    }

    if (geteuid() == 0) {
        if (setgroups(sizeof(kShellGroups) / sizeof(kShellGroups[0]), kShellGroups) != 0) {
            std::fprintf(stderr, "ant_shell_exec: setgroups warn errno=%d\n", errno);
        }
        if (setregid(kShellGid, kShellGid) != 0) {
            std::fprintf(stderr, "ant_shell_exec: setregid failed errno=%d\n", errno);
            return 3;
        }
        if (setreuid(kShellUid, kShellUid) != 0) {
            std::fprintf(stderr, "ant_shell_exec: setreuid failed errno=%d\n", errno);
            return 4;
        }
    }

    execvp(argv[1], &argv[1]);
    std::fprintf(stderr, "ant_shell_exec: execvp(%s) failed errno=%d\n", argv[1], errno);
    return 127;
}
