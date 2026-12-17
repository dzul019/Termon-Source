package com.ilmi.termon.core;

interface IShellUserService {
    String exec(String command, long timeoutMs) = 1;
    void destroy() = 16777114;
}
