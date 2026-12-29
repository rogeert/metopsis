package com.metopsis.core;

/** The end of a run that fills a folder. The folder is locked until then. */
sealed interface FolderCompletion extends FFmpegRun.Completion permits HlsNewPackage, HlsAddition, SeekBarCompletion {

    FolderLock lock();
}
