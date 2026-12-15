package com.ilmi.termon.core;

interface IShellUserService {
    String exec(String command, long timeoutMs);
    void destroy();
}
