package com.dwurdy.dawnmine.testing;

import net.minecraft.SharedConstants;
import net.minecraft.server.Bootstrap;
import org.junit.platform.launcher.LauncherSession;
import org.junit.platform.launcher.LauncherSessionListener;

/** Minecraft 1.20.1 refuses to load its registry classes before its bootstrap, so every test JVM runs that first. */
public final class MinecraftBootstrap implements LauncherSessionListener {
    @Override
    public void launcherSessionOpened(LauncherSession session) {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
    }
}
