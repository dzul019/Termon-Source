package com.ilmi.termon.core;

import com.ilmi.termon.RootShell;
import com.ilmi.termon.Logger;

public class NetworkManager {
    public static void gaming() {
        if (!RootHandler.isRooted()) return;
        RootShell.cmd(
            "if grep -qw bbr /proc/sys/net/ipv4/tcp_available_congestion_control 2>/dev/null; then "
            + "sysctl -w net.core.default_qdisc=fq_codel 2>/dev/null; "
            + "sysctl -w net.ipv4.tcp_congestion_control=bbr 2>/dev/null; fi; true"
        );
        Logger.add("Gaming Network (BBR/fq_codel)");
    }

    public static void idle() {
        if (!RootHandler.isRooted()) return;
        RootShell.cmd("sysctl -w net.ipv4.tcp_congestion_control=cubic 2>/dev/null; true");
        Logger.add("Idle Network");
    }
}
