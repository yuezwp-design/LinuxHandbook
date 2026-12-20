package com.yuez.linuxzs;

import android.content.Context;
import android.system.Os;
import android.util.Log;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.ByteBuffer;
import java.nio.CharBuffer;
import java.nio.charset.CharsetDecoder;
import java.nio.charset.CodingErrorAction;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.atomic.AtomicInteger;

// PTY 会话：busybox/pty 二进制打包在 assets/terminal/，
// 运行时释放到 filesDir 并 chmod +x。
//
// pty helper 协议（实测确认，Go 静态二进制）：
//   argv: pty <cols> <rows> <shell> <home> <filesDir>
//   - 在 <filesDir> 写 .mkshrc（PS1 彩色提示符 / PATH=<filesDir>/bin:$PATH /
//     ls·ll·la·l 别名指向 <filesDir>/bin/busybox / LS_COLORS / 工作区守卫函数）
//   - env: HOME=<home> PWD=<home> TERM=xterm-256color ENV=<filesDir>/.mkshrc
//     （LANG 不设，由上层初始化命令 export）
//   - 以控制终端方式 exec <shell> -i，winsize 按 cols/rows 设置
//   - stdin 原始字节 -> PTY 主端；PTY 输出 -> stdout 原始字节
//   - stdin EOF 时向主端写 EOT；没有 resize 通道（信号/转义序列均不改尺寸）
// 因此尺寸变化走 busybox stty -F /dev/pts/N rows/cols（内核发 SIGWINCH），
// pts 路径经 /proc 扫描定位；失败则保持启动尺寸、仅滚动视口。
final class PtySession {

    interface Listener {
        void onOutput(String text);
        void onExit();
        /** 主线程待喂模拟器的积压字符数；reader 据此背压暂停读 PTY */
        default int backlog() { return 0; }
    }

    private static final String TAG = "TERM";

    private final Context ctx;
    private final Listener listener;
    private File filesDir, homeDir, binDir, ptyFile, busyboxFile;
    private Process proc;
    private OutputStream stdin;
    private Thread reader;
    // 异步写队列：send() 只入队不阻塞调用线程（主线程粘贴大文本不卡 UI），
    // 单 writer 线程串行写 PTY；队列字节上限防无界堆积
    private final LinkedBlockingQueue<byte[]> writeQueue = new LinkedBlockingQueue<>();
    private final AtomicInteger queuedBytes = new AtomicInteger();
    private static final int MAX_QUEUED_BYTES = 1024 * 1024;
    private Thread writer;
    private volatile boolean running;
    private String ptsPath;
    private boolean resizeUnsupported;

    PtySession(Context ctx, Listener listener) {
        this.ctx = ctx.getApplicationContext();
        this.listener = listener;
    }

    File homeDir() { return homeDir; }

    private static boolean isX86_64() {
        String abi = android.os.Build.SUPPORTED_ABIS.length > 0
                ? android.os.Build.SUPPORTED_ABIS[0] : "";
        return abi.startsWith("x86_64");
    }

    /** 当前 ABI 对应的 busybox 资源（避免 x86 误用 ARM 包段错误） */
    static String busyboxAsset() {
        return isX86_64() ? "terminal/busybox-x86_64" : "terminal/busybox";
    }

    /** 当前 ABI 对应的 pty helper（x86 版源码 tools/pty.c，协议与 ARM 版一致） */
    static String ptyAsset() {
        return isX86_64() ? "terminal/pty-x86_64" : "terminal/pty";
    }

    /** 释放二进制 + busybox --install + 写 .shrc；耗时操作，须在后台线程调用 */
    void installEnv() throws Exception {
        filesDir = ctx.getFilesDir();
        homeDir = new File(filesDir, "home");
        binDir = new File(filesDir, "bin");
        //noinspection ResultOfMethodCallIgnored
        homeDir.mkdirs();
        //noinspection ResultOfMethodCallIgnored
        binDir.mkdirs();
        String bbAsset = busyboxAsset();
        busyboxFile = ensureBinary(bbAsset, new File(binDir, "busybox"));
        ptyFile = ensureBinary(ptyAsset(), new File(filesDir, "pty"));
        installApplets();
        writeShrc();
        writeSamples();
    }

    // busybox 全部 applet符号链接到 bin 并入 PATH（.shrc 里 export）。
    // 自愈：链接数不足或关键命令缺失就重跑 --install -s，再逐个补关键链接，
    // 避免旧版只装一半/链接损坏后 ls 在、其它命令全没有。
    private static final String[] KEY_APPLETS = {
        "ls", "cat", "grep", "sed", "awk", "vi", "tar", "gzip", "gunzip",
        "find", "xargs", "top", "ps", "less", "more", "diff", "patch",
        "wget", "ping", "netstat", "ifconfig", "ip", "route", "df", "du",
        "free", "uptime", "chmod", "ln", "sort", "uniq", "cut", "tr",
        "head", "tail", "wc", "tee", "date", "cal", "seq", "tree",
        "unzip", "xz", "bzip2", "md5sum", "sha256sum", "base64",
        "hexdump", "xxd", "strings", "stty", "clear", "env", "which",
    };

    private void installApplets() {
        String[] names = binDir.list();
        int count = names == null ? 0 : names.length;
        boolean missing = count < 300;
        if (!missing) {
            for (String a : KEY_APPLETS) {
                if (!new File(binDir, a).exists()) { missing = true; break; }
            }
        }
        if (missing) {
            try {
                Process p = new ProcessBuilder(busyboxFile.getAbsolutePath(),
                        "--install", "-s", binDir.getAbsolutePath())
                        .redirectErrorStream(true).start();
                try (InputStream in = p.getInputStream()) {
                    byte[] b = new byte[4096];
                    while (in.read(b) > 0) { /* drain */ }
                }
                p.waitFor();
                Log.i(TAG, "busybox --install done");
            } catch (Exception e) {
                Log.w(TAG, "busybox --install fail", e);
            }
        }
        // 关键命令兜底补链接（--install 失败/被 SELinux 拦时至少这些能用）
        for (String a : KEY_APPLETS) {
            File link = new File(binDir, a);
            if (!link.exists()) {
                try {
                    Os.symlink(busyboxFile.getAbsolutePath(),
                            link.getAbsolutePath());
                } catch (Exception e) {
                    Log.w(TAG, "symlink " + a + " fail", e);
                }
            }
        }
        // vim/nano 不是 busybox applet：不能只做符号链接，busybox 按
        // argv0 分发会报 applet not found。用 wrapper 脚本转发到 vi
        // （.shrc 另有 alias 双保险），脚本/子 shell 里敲也能基本编辑，
        // command -v vim/nano 与沙盒一致能找到。
        for (String editor : new String[]{"vim", "nano"}) {
        File vimFile = new File(binDir, editor);
        String vimWrapper = "#!/system/bin/sh\nexec \"$(dirname \"$0\")/vi\" \"$@\"\n";
        boolean vimOk = false;
        try {
            if (vimFile.isFile() && !java.nio.file.Files.isSymbolicLink(vimFile.toPath())) {
                byte[] buf = new byte[(int) Math.min(vimFile.length(), 256)];
                try (InputStream in = new FileInputStream(vimFile)) {
                    int n = in.read(buf);
                    vimOk = n > 0 && vimWrapper.equals(
                            new String(buf, 0, n, StandardCharsets.UTF_8));
                }
            }
        } catch (Exception ignored) { }
        if (!vimOk) {
            // 先删再写，避免 FileOutputStream 跟随旧符号链接写坏 vi/busybox
            //noinspection ResultOfMethodCallIgnored
            vimFile.delete();
            try (OutputStream out = new FileOutputStream(vimFile)) {
                out.write(vimWrapper.getBytes(StandardCharsets.UTF_8));
            } catch (Exception e) {
                Log.w(TAG, "write " + editor + " wrapper fail", e);
            }
            //noinspection ResultOfMethodCallIgnored
            vimFile.setExecutable(true, false);
        }
        }
        // bash/tree 同理补 wrapper：教程脚本首行 #!/bin/bash、命令 bash 脚本名
        // 在手机终端没有真 bash，转发到系统 sh（mksh）可跑教程级脚本；
        // x86 busybox 没有 tree applet（旧版关键链接 tree->busybox 一敲就
        // applet not found），用 find+awk 画目录树，支持 tree [目录] 与 -L 层数。
        installWrapper("bash",
                "#!/system/bin/sh\nexec /system/bin/sh \"$@\"\n");
        installWrapper("tree",
                "#!/system/bin/sh\n"
                + "dir=.; depth=\n"
                + "while [ $# -gt 0 ]; do case \"$1\" in"
                + " -L) depth=$2; shift 2;; -*) shift;;"
                + " *) dir=$1; shift;; esac; done\n"
                + "echo \"$dir\"\n"
                + "find \"$dir\" -mindepth 1 ${depth:+-maxdepth \"$depth\"}"
                + " 2>/dev/null | sort | awk -v base=\"$dir\" '"
                + "{p=$0; sub(\"^\"base\"/?\",\"\",p); n=split(p,a,\"/\");"
                + " ind=\"\"; for(i=1;i<n;i++) ind=ind\"│   \";"
                + " print ind\"├── \"a[n]}'\n");
        String[] after = binDir.list();
        Log.i(TAG, "bin entries=" + (after == null ? 0 : after.length));
    }

    /** bin/ 下 wrapper 脚本自愈写入：内容不一致（含旧符号链接）就重写 */
    private void installWrapper(String name, String body) {
        File f = new File(binDir, name);
        boolean ok = false;
        try {
            if (f.isFile() && !java.nio.file.Files.isSymbolicLink(f.toPath())) {
                byte[] buf = new byte[(int) Math.min(f.length(), 2048)];
                try (InputStream in = new FileInputStream(f)) {
                    int n = in.read(buf);
                    ok = n > 0 && body.equals(
                            new String(buf, 0, n, StandardCharsets.UTF_8));
                }
            }
        } catch (Exception ignored) { }
        if (ok) return;
        //noinspection ResultOfMethodCallIgnored
        f.delete();
        try (OutputStream out = new FileOutputStream(f)) {
            out.write(body.getBytes(StandardCharsets.UTF_8));
        } catch (Exception e) {
            Log.w(TAG, "write " + name + " wrapper fail", e);
        }
        //noinspection ResultOfMethodCallIgnored
        f.setExecutable(true, false);
    }

    private File ensureBinary(String asset, File dst) throws Exception {
        long assetLen = -1;
        try (InputStream in = ctx.getAssets().open(asset)) {
            // AssetInputStream.available() 对未压缩 asset 返回总长；压缩时不可靠，
            // 用长度+存在性做粗判，尺寸不一致才重拷
            assetLen = in.available();
        } catch (Exception ignored) { }
        boolean need = !dst.exists() || dst.length() <= 1024
                || (assetLen > 1024 && dst.length() != assetLen);
        if (need) {
            File tmp = new File(dst.getParentFile(), dst.getName() + ".new");
            try (InputStream in = ctx.getAssets().open(asset);
                 OutputStream out = new FileOutputStream(tmp)) {
                byte[] buf = new byte[16384];
                int n;
                while ((n = in.read(buf)) > 0) out.write(buf, 0, n);
            }
            if (!tmp.renameTo(dst)) {
                try (InputStream in = new FileInputStream(tmp);
                     OutputStream out = new FileOutputStream(dst)) {
                    byte[] buf = new byte[16384];
                    int n;
                    while ((n = in.read(buf)) > 0) out.write(buf, 0, n);
                }
                //noinspection ResultOfMethodCallIgnored
                tmp.delete();
            }
        }
        //noinspection ResultOfMethodCallIgnored
        dst.setExecutable(true, false);
        return dst;
    }

    // .shrc：PATH/别名/彩色/函数/help/cmds/缺失命令友好提示/横幅。
    // 纯文本 PS1（彩色会让 mksh 算错提示符宽度）；初始化时 source 本文件，
    // TerminalActivity 再设一遍 PS1='➜ $(__pp) '，两者一致。
    private void writeShrc() {
        String content =
            "# Linux 命令手册终端配置（自动生成，改动会在下次进入时覆盖）\n"
            + "export PATH=\"$HOME/bin:$HOME/../bin:$PATH\"\n"
            + "export EDITOR=vi VISUAL=vi PAGER=less LESS=-R\n"
            + "export HISTFILE=$HOME/.sh_history HISTSIZE=1000\n"
            + "export LS_COLORS='di=1;34:ln=1;36:ex=1;32:*.tar=1;31:*.zip=1;31:*.gz=1;31:*.xz=1;31:*.bz2=1;31:*.jpg=1;35:*.png=1;35:*.gif=1;35:*.mp3=1;35:*.mp4=1;35:*.sh=1;32'\n"
            + "export GREP_COLORS='ms=01;31:mc=01;31:sl=:cx=:fn=35:ln=32:bn=32:se=36'\n"
            + "ls --color=auto / >/dev/null 2>&1 && alias ls='ls --color=auto'\n"
            + "echo x | grep --color=auto x >/dev/null 2>&1 && alias grep='grep --color=auto'\n"
            + "echo x | egrep --color=auto x >/dev/null 2>&1 && alias egrep='egrep --color=auto'\n"
            + "echo x | fgrep --color=auto x >/dev/null 2>&1 && alias fgrep='fgrep --color=auto'\n"
            + "alias ll='ls -la'\n"
            + "alias la='ls -A'\n"
            + "alias l='ls -CF'\n"
            + "alias lh='ls -lah'\n"
            + "alias ..='cd ..'\n"
            + "alias ...='cd ../..'\n"
            + "alias ....='cd ../../..'\n"
            + "alias cls='clear'\n"
            + "alias md='mkdir -p'\n"
            + "alias rd='rmdir'\n"
            + "alias h='fc -l'\n"
            + "alias ports='netstat -tln'\n"
            + "alias mem='free -h'\n"
            + "alias disk='df -h'\n"
            + "alias now='date \"+%Y-%m-%d %H:%M:%S\"'\n"
            + "alias vim='vi'\n"
            + "alias nano='vi'\n"
            + "__pp(){ p=$PWD; case \"$p\" in \"$HOME\") p='~';; \"$HOME\"/*) p=\"~${p#$HOME}\";; */files/home) p='~';; */files/home/*) p=\"~/${p##*/files/home/}\";; esac; if [ ${#p} -gt 28 ]; then p=\"$(printf %s \"$p\"|cut -c1-12)…$(printf %s \"$p\"|tail -c 13)\"; fi; printf %s \"$p\"; }\n"
            + "PS1='➜ $(__pp) '\n"
            + "mkcd(){ mkdir -p \"$1\" && cd \"$1\"; }\n"
            + "bak(){ cp -a \"$1\" \"$1.bak-$(date +%Y%m%d%H%M%S)\" && echo \"已备份 $1\"; }\n"
            + "ff(){ find . -iname \"*$1*\" 2>/dev/null; }\n"
            + "ftext(){ grep -rn -- \"$1\" . 2>/dev/null | head -50; }\n"
            + "big(){ du -ah \"${1:-.}\" 2>/dev/null | sort -rh | head -20; }\n"
            + "count(){ ls -A \"${1:-.}\" | wc -l; }\n"
            + "calc(){ awk \"BEGIN{print $*}\"; }\n"
            + "extract(){ case \"$1\" in *.tar.gz|*.tgz) tar -xzf \"$1\";; *.tar.xz) tar -xJf \"$1\";; *.tar.bz2) tar -xjf \"$1\";; *.tar) tar -xf \"$1\";; *.zip) unzip -o \"$1\";; *.gz) gunzip -k \"$1\";; *.xz) unxz -k \"$1\";; *.bz2) bunzip2 -k \"$1\";; *) echo \"不认识的压缩格式: $1（支持 tar/tar.gz/tar.xz/tar.bz2/zip/gz/xz/bz2）\";; esac; }\n"
            + "serve(){ p=${1:-8080}; echo \"http://127.0.0.1:$p/  Ctrl-C 停止\"; httpd -f -p $p -h .; }\n"
            + "sysinfo(){ echo \"== 系统\"; uname -a; echo \"== 运行时间\"; uptime; echo \"== 内存\"; free -h; echo \"== 磁盘\"; df -h .; echo \"== 网络\"; ifconfig 2>/dev/null | grep -E '^[a-z]|inet '; }\n"
            + "cmds(){ echo \"可用命令 $(busybox --list | wc -l | tr -d ' ') 个（busybox applet，全部已链接到 PATH）:\"; busybox --list | tr '\\n' ' '; echo; echo \"另有别名 ll/la/.. /cls/ports/mem/disk，函数 mkcd/extract/bak/ff/ftext/big/calc/serve/sysinfo，输入 help 看说明\"; }\n"
            + "__missing(){ printf '\\033[1;33m%s 在这个终端里没有\\033[0m\\n  %s\\n' \"$1\" \"$2\"; return 127; }\n"
            + "git(){ __missing git '手机终端没有 git。看文件用 ls/cat，备份用 bak 文件，压缩用 tar -czf 包.tar.gz 目录'; }\n"
            + "python(){ __missing python '没有 Python。算数用 calc 1+2*3，文本处理用 awk/sed/grep，脚本用 sh 写 .sh'; }\n"
            + "python3(){ __missing python3 '没有 Python。算数用 calc 1+2*3，文本处理用 awk/sed/grep，脚本用 sh 写 .sh'; }\n"
            + "pip(){ __missing pip '没有 Python/pip，终端命令都是 busybox 自带的，输入 cmds 看清单'; }\n"
            + "pip3(){ __missing pip3 '没有 Python/pip，终端命令都是 busybox 自带的，输入 cmds 看清单'; }\n"
            + "curl(){ __missing curl '没有 curl，下载用 wget 地址，查看网页用 wget -qO- 地址'; }\n"
            + "zip(){ __missing zip '没有 zip 打包，压缩用 tar -czf 包.tar.gz 目录；解 zip 用 unzip 包.zip'; }\n"
            + "emacs(){ __missing emacs '没有 emacs，编辑用 vi 文件（:wq 保存退出）'; }\n"
            + "systemctl(){ __missing systemctl '手机上没有 systemd 服务管理，看进程用 ps / top'; }\n"
            + "service(){ __missing service '手机上没有系统服务管理，看进程用 ps / top'; }\n"
            + "apt(){ __missing apt '不能装软件包，busybox 命令已内置，输入 cmds 看清单'; }\n"
            + "dpkg(){ __missing dpkg '不能装软件包，busybox 命令已内置，输入 cmds 看清单'; }\n"
            + "yum(){ __missing yum '不能装软件包，busybox 命令已内置，输入 cmds 看清单'; }\n"
            + "dnf(){ __missing dnf '不能装软件包，busybox 命令已内置，输入 cmds 看清单'; }\n"
            + "pacman(){ __missing pacman '不能装软件包，busybox 命令已内置，输入 cmds 看清单'; }\n"
            + "docker(){ __missing docker '手机终端跑不了 docker，这里就是 busybox 环境'; }\n"
            + "java(){ __missing java '终端里没有 Java 运行时，脚本用 sh，算数用 calc'; }\n"
            + "node(){ __missing node '终端里没有 Node.js，脚本用 sh，文本处理用 awk/sed'; }\n"
            + "npm(){ __missing npm '终端里没有 Node.js/npm，输入 cmds 看可用命令'; }\n"
            + "ssh(){ __missing ssh '没有 ssh 客户端。局域网探测可用 ping / nc / wget'; }\n"
            + "scp(){ __missing scp '没有 scp。下载文件用 wget 地址，传文件可 serve 起临时 HTTP 服务'; }\n"
            + "gcc(){ __missing gcc '没有编译器，不能编译 C。脚本用 sh 写 .sh 直接跑'; }\n"
            + "make(){ __missing make '没有 make/编译器，脚本用 sh 写 .sh 直接跑'; }\n"
            + "sudo(){ __missing sudo '没有 root，也不需要：家目录里随便操作，系统目录改不了'; }\n"
            + "hostnamectl(){ __missing hostnamectl '手机上没有 systemd 主机名管理，看主机名用 hostname'; }\n"
            + "timedatectl(){ __missing timedatectl '手机上没有 systemd 时间管理，看时间用 date'; }\n"
            + "nmcli(){ __missing nmcli '手机上没有 NetworkManager，看网络用 ifconfig / ip addr'; }\n"
            + "dig(){ __missing dig '没有 dig，查 DNS 解析用 nslookup 域名'; }\n"
            + "lsblk(){ __missing lsblk '没有 lsblk，看空间与挂载用 df -h / mount'; }\n"
            + "setfacl(){ __missing setfacl '手机文件系统不支持 ACL，权限用 chmod / chown 概念练习'; }\n"
            + "getfacl(){ __missing getfacl '手机文件系统不支持 ACL，看权限用 ls -l'; }\n"
            + "mysql(){ __missing mysql '终端里没有 MySQL，部署类教程请在 RHEL 虚拟机做'; }\n"
            + "whereis(){ __missing whereis '没有 whereis，找命令位置用 which 命令，找文件用 ff 名字'; }\n"
            + "sl(){ __missing sl '没有 sl 小火车（这是 ls 敲反了？）列文件用 ls / ll'; }\n"
            + "lscpu(){ __missing lscpu '没有 lscpu，看 CPU 用 cat /proc/cpuinfo，核心数用 nproc'; }\n"
            + "ss(){ __missing ss '没有 iproute2 的 ss，看端口连接用 netstat -tln（别名 ports）'; }\n"
            + "getent(){ __missing getent '没有 getent，看用户/主机映射用 cat /etc/passwd 或 /etc/hosts'; }\n"
            + "mvn(){ __missing mvn '终端里没有 Maven/Java 构建环境，部署类教程请在 RHEL 虚拟机做'; }\n"
            + "help() {\n"
            + "  printf '\\033[1;36m常用命令\\033[0m（全部清单输入 cmds）\\n'\n"
            + "  printf '  ll / tree        列文件\\n'\n"
            + "  printf '  cd 目录 / ..     进入 / 返回上级\\n'\n"
            + "  printf '  cat 文件 查看；vi 文件 编辑\\n'\n"
            + "  printf '  grep 词 文件     搜索；ftext 词 全目录搜\\n'\n"
            + "  printf '  ff 名字          按文件名找；big 看大文件\\n'\n"
            + "  printf '  extract 包 解压；tar 压缩\\n'\n"
            + "  printf '  wget 地址 下载；serve 网页服务\\n'\n"
            + "  printf '  top 进程；ports 端口\\n'\n"
            + "  printf '  df -h / free -h  磁盘 / 内存（disk / mem）\\n'\n"
            + "  printf '  ping / ifconfig / netstat  网络\\n'\n"
            + "  printf '  calc 1+2*3       计算器；bak 文件 备份\\n'\n"
            + "  printf '  ↑↓ 翻历史，Tab 补全文件名，Ctrl-C 中断\\n'\n"
            + "  printf '  没有 git/python/apt，会提示替代\\n'\n"
            + "}\n"
            + "printf '\\033[1;36mLinux 命令手册 · 终端\\033[0m（%s 个命令）\\n' \"$(busybox --list 2>/dev/null | wc -l | tr -d ' ')\"\n"
            + "printf '输入 \\033[1;32mhelp\\033[0m 看常用命令，\\033[1;32mcmds\\033[0m 看全部\\n\\n'\n";
        try (OutputStream out = new FileOutputStream(new File(homeDir, ".shrc"))) {
            out.write(content.getBytes(StandardCharsets.UTF_8));
        } catch (Exception e) {
            Log.w(TAG, "write .shrc fail", e);
        }
    }

    // 预装脚本/说明：只在不存在时写，不覆盖用户改动。~/bin 已入 PATH。
    private void writeSamples() {
        File homeBin = new File(homeDir, "bin");
        //noinspection ResultOfMethodCallIgnored
        homeBin.mkdirs();
        writeIfAbsent(new File(homeBin, "sysinfo"),
            "#!/bin/sh\n"
            + "echo \"== 系统\"; uname -a\n"
            + "echo \"== 运行时间\"; uptime\n"
            + "echo \"== 内存\"; free -h\n"
            + "echo \"== 磁盘\"; df -h .\n"
            + "echo \"== 网络\"; ifconfig 2>/dev/null | grep -E '^[a-z]|inet '\n",
            true);
        writeIfAbsent(new File(homeBin, "hello"),
            "#!/bin/sh\n"
            + "echo \"你好，$USER！今天是 $(date '+%Y-%m-%d %H:%M')\"\n"
            + "echo \"当前目录 $(pwd)，共 $(ls -A | wc -l) 个文件\"\n"
            + "echo \"输入 help 看常用命令，cmds 看全部\"\n",
            true);
        // 名字带数字/连字符的不能作 shell 函数，放 ~/bin 桩脚本给友好提示
        writeIfAbsent(new File(homeBin, "7z"),
            "#!/bin/sh\n"
            + "echo '7z 在这个终端里没有'\n"
            + "echo '  解压用 extract 文件（支持 tar.gz/zip/xz 等）'\n"
            + "exit 127\n",
            true);
        writeIfAbsent(new File(homeBin, "apt-get"),
            "#!/bin/sh\n"
            + "echo 'apt-get 在这个终端里没有'\n"
            + "echo '  不能装软件包，busybox 命令已内置，输入 cmds 看清单'\n"
            + "exit 127\n",
            true);
        for (String[] stub : new String[][]{
                {"ssh-keygen", "没有 OpenSSH 工具，密钥生成请在电脑/RHEL 虚拟机做"},
                {"ssh-copy-id", "没有 OpenSSH 工具，免密登录请在电脑/RHEL 虚拟机做"},
                {"firewall-cmd", "手机上没有 firewalld，看端口用 ports（netstat -tln）"},
                {"redis-cli", "终端里没有 Redis，部署类教程请在 RHEL 虚拟机做"}}) {
            writeIfAbsent(new File(homeBin, stub[0]),
                "#!/bin/sh\n"
                + "echo '" + stub[0] + " 在这个终端里没有'\n"
                + "echo '  " + stub[1] + "'\n"
                + "exit 127\n",
                true);
        }
        writeIfAbsent(new File(homeDir, "README-终端.txt"),
            "Linux 命令手册 · 终端说明\n"
            + "========================\n"
            + "这里是 busybox 环境，命令全部可用（输入 cmds 看清单）。\n\n"
            + "常用：ll 列文件 / cd 进目录 / .. 返回上级 / cat 看文件 / vi 编辑\n"
            + "      grep 搜索 / tar 压缩 / extract 解压 / wget 下载 / top 进程\n"
            + "快捷：↑↓ 翻历史，Tab 补全，Ctrl-C 中断，Ctrl-L 清屏\n"
            + "函数：mkcd 新建并进入，bak 备份，ff 找文件，ftext 全目录搜，\n"
            + "      big 看大文件，calc 计算器，serve 临时网页服务，sysinfo 系统信息\n"
            + "没有：git / python / curl / apt / systemctl（敲了会提示替代办法）\n"
            + "自己的脚本放 ~/bin/ 并 chmod +x，之后直接敲名字就能跑。\n"
            + "文件都在终端家目录里，卸载应用会清除，重要文件请备份。\n",
            false);
        writeIfAbsent(new File(homeDir, "hello.sh"),
            "#!/bin/sh\n"
            + "# 示例脚本：sh hello.sh 运行，或 chmod +x hello.sh 后 ./hello.sh\n"
            + "for i in 1 2 3; do echo \"第 $i 次：$(date +%H:%M:%S)\"; sleep 1; done\n"
            + "echo \"家目录文件：\"; ls -A\n",
            true);
    }

    private void writeIfAbsent(File f, String content, boolean executable) {
        if (f.exists()) return;
        try (OutputStream out = new FileOutputStream(f)) {
            out.write(content.getBytes(StandardCharsets.UTF_8));
            if (executable) {
                //noinspection ResultOfMethodCallIgnored
                f.setExecutable(true, false);
            }
        } catch (Exception e) {
            Log.w(TAG, "write sample " + f.getName() + " fail", e);
        }
    }

    private volatile int generation;

    synchronized void start(int cols, int rows) throws Exception {
        final int gen = ++generation;
        resizeUnsupported = false;
        ProcessBuilder pb = new ProcessBuilder(
                ptyFile.getAbsolutePath(),
                String.valueOf(cols), String.valueOf(rows),
                "/system/bin/sh",
                homeDir.getAbsolutePath(),
                filesDir.getAbsolutePath());
        pb.redirectErrorStream(true);
        proc = pb.start();
        stdin = proc.getOutputStream();
        running = true;
        ptsPath = null;
        InputStream stdout = proc.getInputStream();
        reader = new Thread(() -> readLoop(stdout, gen), "pty-reader");
        reader.setDaemon(true);
        reader.start();
        writeQueue.clear();
        queuedBytes.set(0);
        final OutputStream out = stdin;
        writer = new Thread(() -> writeLoop(out, gen), "pty-writer");
        writer.setDaemon(true);
        writer.start();
        Log.i(TAG, "pty " + cols + "x" + rows);
    }

    private void readLoop(InputStream in, int gen) {
        CharsetDecoder dec = StandardCharsets.UTF_8.newDecoder()
                .onMalformedInput(CodingErrorAction.REPLACE)
                .onUnmappableCharacter(CodingErrorAction.REPLACE);
        byte[] buf = new byte[16384];
        ByteBuffer pending = ByteBuffer.allocate(65536);
        try {
            int n;
            while (gen == generation && running && (n = in.read(buf)) > 0) {
                // 背压：下游积压过大时暂停读（洪泛命令被 PTY 缓冲自然限速，
                // 不丢数据、不空转解码）；destroy/换代时立即退出等待
                while (gen == generation && running && listener.backlog() > 512 * 1024) {
                    try { Thread.sleep(20); } catch (InterruptedException e) { return; }
                }
                if (gen != generation || !running) break;
                if (pending.remaining() < n) {
                    // 极端情况：残字节堆积，先强制解码
                    pending.flip();
                    emit(dec, pending, true);
                    pending.clear();
                }
                pending.put(buf, 0, n);
                pending.flip();
                emit(dec, pending, false);
                pending.compact();
            }
        } catch (Exception e) {
            if (gen == generation && running) Log.w(TAG, "pty read end", e);
        }
        if (gen == generation && running) {
            running = false;
            listener.onExit();
        }
    }

    private void emit(CharsetDecoder dec, ByteBuffer bytes, boolean end) {
        CharBuffer cb = CharBuffer.allocate(32768);
        while (true) {
            java.nio.charset.CoderResult r = dec.decode(bytes, cb, end);
            cb.flip();
            if (cb.hasRemaining()) listener.onOutput(cb.toString());
            cb.clear();
            if (!r.isOverflow()) break;
        }
        if (end) {
            dec.flush(cb);
            cb.flip();
            if (cb.hasRemaining()) listener.onOutput(cb.toString());
        }
    }

    /** 非阻塞入队；超上限丢弃本次输入并记录（正常键入/粘贴远达不到） */
    void send(String text) {
        if (!running || stdin == null || text == null || text.isEmpty()) return;
        byte[] b = text.getBytes(StandardCharsets.UTF_8);
        if (queuedBytes.addAndGet(b.length) > MAX_QUEUED_BYTES) {
            queuedBytes.addAndGet(-b.length);
            Log.w(TAG, "pty write queue full, drop " + b.length + "B");
            return;
        }
        writeQueue.offer(b);
    }

    private void writeLoop(OutputStream out, int gen) {
        try {
            while (gen == generation && running) {
                byte[] b = writeQueue.take();
                queuedBytes.addAndGet(-b.length);
                if (gen != generation || !running) break;
                out.write(b);
                // 合并已排队的后续块再 flush，减少系统调用
                byte[] more;
                while ((more = writeQueue.poll()) != null) {
                    queuedBytes.addAndGet(-more.length);
                    out.write(more);
                }
                out.flush();
            }
        } catch (InterruptedException e) {
            // destroy 中断，正常退出
        } catch (Exception e) {
            if (gen == generation && running) Log.w(TAG, "pty send fail", e);
        }
    }

    boolean isRunning() { return running; }

    /**
     * 通知 PTY 新尺寸：busybox stty -F /dev/pts/N rows/cols。
     * 须在后台线程调用；返回是否成功。失败一次后不再重试（回退固定网格）。
     */
    boolean resize(int cols, int rows) {
        if (!running || resizeUnsupported) return false;
        cols = Math.max(10, Math.min(cols, 500));
        rows = Math.max(3, Math.min(rows, 300));
        try {
            if (ptsPath == null) ptsPath = findPtsPath();
            if (ptsPath == null) {
                // 可能是子进程还没起来：下次尺寸变化再试，不永久禁用
                Log.w(TAG, "resize: pts not found yet, will retry");
                return false;
            }
            Process p = new ProcessBuilder(busyboxFile.getAbsolutePath(), "stty",
                    "-F", ptsPath, "rows", String.valueOf(rows),
                    "cols", String.valueOf(cols))
                    .redirectErrorStream(true).start();
            // 吞掉输出防阻塞
            try (InputStream in = p.getInputStream()) {
                byte[] b = new byte[1024];
                while (in.read(b) > 0) { /* drain */ }
            }
            int rc = p.waitFor();
            if (rc != 0) {
                resizeUnsupported = true;
                Log.w(TAG, "resize: stty rc=" + rc + ", keep fixed grid");
                return false;
            }
            Log.i(TAG, "resize ok " + cols + "x" + rows + " via " + ptsPath);
            return true;
        } catch (Exception e) {
            resizeUnsupported = true;
            Log.w(TAG, "resize fail, keep fixed grid", e);
            return false;
        }
    }

    /** /proc 扫描：cmdline 含 pty 路径的进程 -> 其子进程(shell) -> fd/0 的 pts 路径 */
    private String findPtsPath() {
        File procDir = new File("/proc");
        File[] entries = procDir.listFiles();
        if (entries == null) return null;
        String ptyPath = ptyFile.getAbsolutePath();
        int ptyPid = -1;
        for (File e : entries) {
            if (!isNumeric(e.getName())) continue;
            String cmd = readProcFile(new File(e, "cmdline"));
            if (cmd != null && cmd.contains(ptyPath)) {
                ptyPid = Integer.parseInt(e.getName());
                break;
            }
        }
        if (ptyPid < 0) return null;
        for (File e : entries) {
            if (!isNumeric(e.getName())) continue;
            int pid = Integer.parseInt(e.getName());
            if (pid == ptyPid) continue;
            if (ppidOf(e) != ptyPid) continue;
            try {
                String target = Os.readlink(new File(e, "fd/0").getAbsolutePath());
                if (target != null && target.startsWith("/dev/pts/")) return target;
            } catch (Exception ignored) { }
        }
        return null;
    }

    private static boolean isNumeric(String s) {
        if (s.isEmpty()) return false;
        for (int i = 0; i < s.length(); i++) {
            if (!Character.isDigit(s.charAt(i))) return false;
        }
        return true;
    }

    private static String readProcFile(File f) {
        try {
            byte[] data;
            try (InputStream in = new FileInputStream(f)) {
                java.io.ByteArrayOutputStream bos = new java.io.ByteArrayOutputStream();
                byte[] buf = new byte[4096];
                int n;
                while ((n = in.read(buf)) > 0) bos.write(buf, 0, n);
                data = bos.toByteArray();
            }
            return new String(data, StandardCharsets.UTF_8).replace('\0', ' ');
        } catch (Exception e) {
            return null;
        }
    }

    private static int ppidOf(File procEntry) {
        String stat = readProcFile(new File(procEntry, "stat"));
        if (stat == null) return -1;
        int close = stat.lastIndexOf(')');
        if (close < 0) return -1;
        String[] parts = stat.substring(close + 2).split(" ");
        // parts[0]=state parts[1]=ppid
        if (parts.length < 2) return -1;
        try { return Integer.parseInt(parts[1]); } catch (Exception e) { return -1; }
    }

    synchronized void destroy() {
        generation++;
        running = false;
        writeQueue.clear();
        queuedBytes.set(0);
        if (writer != null) writer.interrupt();
        writer = null;
        if (reader != null) reader.interrupt();
        reader = null;
        try { if (stdin != null) stdin.close(); } catch (Exception ignored) { }
        try { if (proc != null) proc.destroy(); } catch (Exception ignored) { }
        proc = null;
        stdin = null;
    }

    /** 重置终端：删 pty/bin/home（下次 installEnv 重新释放），须在后台线程 */
    void wipeInstalled() {
        destroy();
        if (filesDir == null) filesDir = ctx.getFilesDir();
        deleteRec(new File(filesDir, "pty"));
        deleteRec(new File(filesDir, "bin"));
        deleteRec(new File(filesDir, "home"));
        deleteRec(new File(filesDir, ".mkshrc"));
        resizeUnsupported = false;
        ptsPath = null;
    }

    private static void deleteRec(File f) {
        try {
            if (java.nio.file.Files.isSymbolicLink(f.toPath())) {
                f.delete();
                return;
            }
        } catch (Exception ignored) {}
        if (f.isDirectory()) {
            File[] kids = f.listFiles();
            if (kids != null) for (File k : kids) deleteRec(k);
        }
        //noinspection ResultOfMethodCallIgnored
        f.delete();
    }
}
