#define _GNU_SOURCE
#include <stdio.h>
#include <stdlib.h>
#include <string.h>
#include <unistd.h>
#include <fcntl.h>
#include <errno.h>
#include <poll.h>
#include <signal.h>
#include <sys/ioctl.h>
#include <sys/types.h>
#include <sys/wait.h>
#include <termios.h>

static int write_all(int fd, const char *buf, ssize_t n) {
    while (n > 0) {
        ssize_t w = write(fd, buf, n);
        if (w < 0) { if (errno == EINTR) continue; return -1; }
        buf += w; n -= w;
    }
    return 0;
}

int main(int argc, char **argv) {
    if (argc < 6) { fprintf(stderr, "usage: pty cols rows shell home filesDir\n"); return 2; }
    int cols = atoi(argv[1]); if (cols < 10) cols = 80;
    int rows = atoi(argv[2]); if (rows < 5) rows = 24;
    const char *shell = argv[3];
    const char *home = argv[4];
    const char *files = argv[5];

    char rcpath[1024];
    snprintf(rcpath, sizeof(rcpath), "%s/.mkshrc", files);
    FILE *rc = fopen(rcpath, "w");
    if (rc) {
        fprintf(rc, "export PATH=\"%s/bin:$PATH\"\n", files);
        fprintf(rc, "alias ls='%s/bin/busybox ls --color=auto'\n", files);
        fprintf(rc, "alias ll='%s/bin/busybox ls -la'\n", files);
        fprintf(rc, "alias la='%s/bin/busybox ls -A'\n", files);
        fprintf(rc, "alias l='%s/bin/busybox ls -CF'\n", files);
        fprintf(rc, "export LS_COLORS='di=1;34:ln=1;36:ex=1;32'\n");
        fprintf(rc, "PS1='\xe2\x9e\x9c $(pwd) '\n");
        fclose(rc);
    }

    int master = open("/dev/ptmx", O_RDWR | O_NOCTTY);
    if (master < 0) { perror("open ptmx"); return 1; }
    if (grantpt(master) != 0 || unlockpt(master) != 0) { perror("grantpt"); return 1; }
    char *slave_name = ptsname(master);
    if (!slave_name) { perror("ptsname"); return 1; }
    struct winsize ws; memset(&ws, 0, sizeof(ws));
    ws.ws_col = (unsigned short)cols; ws.ws_row = (unsigned short)rows;
    ioctl(master, TIOCSWINSZ, &ws);

    pid_t pid = fork();
    if (pid < 0) { perror("fork"); return 1; }
    if (pid == 0) {
        close(master);
        setsid();
        int slave = open(slave_name, O_RDWR);
        if (slave < 0) _exit(127);
        ioctl(slave, TIOCSCTTY, 0);
        dup2(slave, 0); dup2(slave, 1); dup2(slave, 2);
        if (slave > 2) close(slave);
        if (chdir(home) != 0) { /* keep cwd */ }
        setenv("HOME", home, 1);
        setenv("PWD", home, 1);
        setenv("TERM", "xterm-256color", 1);
        setenv("ENV", rcpath, 1);
        execl(shell, shell, "-i", (char*)NULL);
        _exit(127);
    }

    signal(SIGPIPE, SIG_IGN);
    int stdin_open = 1, master_open = 1;
    char buf[16384];
    while (master_open) {
        struct pollfd pfds[2];
        pfds[0].fd = stdin_open ? 0 : -1; pfds[0].events = POLLIN; pfds[0].revents = 0;
        pfds[1].fd = master; pfds[1].events = POLLIN; pfds[1].revents = 0;
        int r = poll(pfds, 2, 500);
        if (r < 0) { if (errno == EINTR) continue; break; }
        if (stdin_open && (pfds[0].revents & (POLLIN | POLLHUP | POLLERR))) {
            ssize_t n = read(0, buf, sizeof(buf));
            if (n > 0) { if (write_all(master, buf, n) < 0) master_open = 0; }
            else if (n == 0 || (errno != EINTR && errno != EAGAIN)) {
                char eot = 4; write_all(master, &eot, 1);
                stdin_open = 0;
            }
        }
        if (pfds[1].revents & (POLLIN | POLLHUP | POLLERR)) {
            ssize_t n = read(master, buf, sizeof(buf));
            if (n > 0) { if (write_all(1, buf, n) < 0) break; }
            else if (n == 0 || (errno != EINTR && errno != EAGAIN)) master_open = 0;
        }
        int status; pid_t w = waitpid(pid, &status, WNOHANG);
        if (w == pid && r == 0) {
            /* child gone and no pending output */
            ssize_t n;
            int flags = fcntl(master, F_GETFL); fcntl(master, F_SETFL, flags | O_NONBLOCK);
            while ((n = read(master, buf, sizeof(buf))) > 0) write_all(1, buf, n);
            break;
        }
    }
    int status = 0;
    kill(pid, SIGHUP);
    waitpid(pid, &status, 0);
    close(master);
    return WIFEXITED(status) ? WEXITSTATUS(status) : 0;
}
