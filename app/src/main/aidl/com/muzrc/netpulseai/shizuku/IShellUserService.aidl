package com.muzrc.netpulseai.shizuku;

import android.os.ParcelFileDescriptor;

interface IShellUserService {
    void destroy() = 16777114;
    String execCommand(String command, int timeoutSec) = 1;
    String installApkFd(in ParcelFileDescriptor pfd, long sizeBytes) = 2;
}
