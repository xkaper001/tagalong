package dev.xkaper.tagalong.core.privileged;

/** Takes a number from the app's own list. There is no way to pass text or a command. */
interface ISwitchService {
    void destroy() = 16777114; // Fixed by Shizuku.
    boolean run(int command) = 1;
}
