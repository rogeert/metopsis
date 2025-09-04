package com.metopsis.impl.utils;

import lombok.extern.slf4j.Slf4j;
import org.apache.commons.io.FileUtils;
import org.apache.commons.io.FilenameUtils;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.Collection;
import java.util.Collections;
import java.util.List;

@Slf4j
public class MetopsisFileUtils {

    private MetopsisFileUtils() {}

    public static Path createFoldersIfNotExist(String path) {
        File dir = new File(path);
        try {
            FileUtils.forceMkdir(dir);
        } catch (IOException e) {
            log.error("Error creating folders: {}", e.getMessage());
        }
        return dir.toPath();
    }

    public static String navigateToParentDirectory(String filePath) {
        return FilenameUtils.getFullPathNoEndSeparator(filePath);
    }

    public static String getFileName(String path) {
        return FilenameUtils.getName(path);
    }

    public static String getFileNameWithoutExtension(String path) {
        return FilenameUtils.getBaseName(path);
    }

    public static String getFileExtension(String path) {
        return FilenameUtils.getExtension(path);
    }

    public static String getFilePath(String path) {
        return FilenameUtils.getFullPath(path);
    }

    public static long getFileSize(String path) {
        return FileUtils.sizeOf(new File(path));
    }

    public static void appendLineToFile(File file, Collection<String> lines) {
        try {
            FileUtils.writeLines(file, StandardCharsets.UTF_8.name(), lines, true);
        } catch (IOException e) {
            log.error("Error while appending lines to file", e);
        }
    }

    public static long getFolderSize(String folderPath) {
        return FileUtils.sizeOfDirectory(new File(folderPath));
    }

    public static boolean deleteFolderAndItsContent(String path) {
        try {
            FileUtils.deleteDirectory(new File(path));
            return true;
        } catch (IOException e) {
            log.error("Error deleting folder: {}", e.getMessage());
            return false;
        }
    }

    public static List<String> readLines(File file) {
        try {
            return FileUtils.readLines(file, StandardCharsets.UTF_8);
        } catch (IOException e) {
            log.error("Error while reading lines from file", e);
            return Collections.emptyList();
        }
    }

    public static String wrapInFolder(String outputPath, String folderName) {
        return Path.of(outputPath, folderName).toString() + File.separator;
    }

    public static boolean isVideoFile(String path) {
        String ext = FilenameUtils.getExtension(path).toLowerCase();
        return ext.equals("mp4") || ext.equals("mkv") || ext.equals("avi");
    }

    public static boolean isAudioFile(String path) {
        String ext = FilenameUtils.getExtension(path).toLowerCase();
        return ext.equals("mp3") || ext.equals("wav") || ext.equals("flac");
    }

    public static boolean isMultimediaFile(String path) {
        return isVideoFile(path) || isAudioFile(path);
    }
}