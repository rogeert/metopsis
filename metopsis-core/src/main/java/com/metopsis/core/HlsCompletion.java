package com.metopsis.core;

/** The end of a run that writes to the folder of a package. The folder is locked until then. */
sealed interface HlsCompletion extends FFmpegRun.Completion permits HlsNewPackage, HlsAddition {

    HlsFolderLock lock();
}
