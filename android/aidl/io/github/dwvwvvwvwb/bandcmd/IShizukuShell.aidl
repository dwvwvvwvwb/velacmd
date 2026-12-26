package io.github.dwvwvvwvwb.bandcmd;

interface IShizukuShell {
    // Shizuku 服务端保留的销毁方法（transaction code 固定）
    void destroy() = 16777114;

    // 返回 "EXIT:<code>\n<合并后的 stdout/stderr>"
    String exec(String cmd, int timeoutSec) = 1;
}
