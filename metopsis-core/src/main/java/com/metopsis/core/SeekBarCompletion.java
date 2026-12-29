package com.metopsis.core;

import com.metopsis.core.RunResult.Ending;
import java.io.IOException;
import java.io.RandomAccessFile;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.List;
import java.util.function.BooleanSupplier;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/** The folder of previews for a seek bar: made ready before the run, and completed with the WebVTT file after it. */
record SeekBarCompletion(SeekBarPlan plan, FolderLock lock) implements FolderCompletion {

    private static final Logger LOG = LoggerFactory.getLogger(SeekBarCompletion.class);

    private static final String UNFINISHED_WEB_VTT = SeekBarPlan.WEB_VTT + ".new";

    /** The last two bytes of every JPEG file. */
    private static final int END_OF_JPEG = 0xFFD9;
    private static final String READ_ONLY = "r";

    /** @throws UnusableFolderException if the folder can't be used */
    static SeekBarCompletion prepare(SeekBarPlan plan) throws UnusableFolderException {
        Path folder = plan.folder();
        try {
            if (Files.exists(folder, LinkOption.NOFOLLOW_LINKS)) {
                // Before the lock, so that nothing at all changes in a folder that can't be used.
                earlierFiles(plan);
            } else {
                Files.createDirectory(folder);
            }
            FolderLock lock = FolderLock.take(folder);
            try {
                // Again, because another run may have ended just before the lock was free.
                delete(earlierFiles(plan));
                return new SeekBarCompletion(plan, lock);
            } catch (IOException | UnusableFolderException | RuntimeException e) {
                lock.close();
                throw e;
            }
        } catch (IOException e) {
            throw UnusableFolderException.because(e, folder);
        }
    }

    /**
     * Earlier previews, with the WebVTT file first, so that what is only half deleted doesn't look usable.
     *
     * @throws UnusableFolderException if they may not be deleted, or if there is anything else
     */
    private static List<Path> earlierFiles(SeekBarPlan plan) throws IOException, UnusableFolderException {
        Path folder = plan.folder();
        if (!Files.isDirectory(folder)) {
            throw new UnusableFolderException("\"" + folder + "\" is a file, but the previews need a folder.", null);
        }
        List<Path> files = filesIn(folder);
        if (!files.isEmpty() && !plan.settings().overwrites()) {
            throw new UnusableFolderException("The folder \"" + folder + "\" isn't empty. Choose a new one, or call"
                    + " overwrite() on the previews to replace earlier ones.", null);
        }
        for (Path file : files) {
            if (!isPreview(file)) {
                throw new UnusableFolderException("The folder \"" + folder + "\" has something in it that isn't part of"
                        + " such previews: \"" + file.getFileName() + "\". Nothing was deleted. Move it away, or choose"
                        + " another folder.", null);
            }
        }
        Path webVtt = folder.resolve(SeekBarPlan.WEB_VTT);
        if (files.remove(webVtt)) {
            files.addFirst(webVtt);
        }
        return files;
    }

    /** Without the lock. */
    private static List<Path> filesIn(Path folder) throws IOException {
        List<Path> files = HlsFolder.entries(folder);
        files.remove(folder.resolve(FolderLock.NAME));
        return files;
    }

    private static boolean isPreview(Path file) {
        String name = file.getFileName().toString();
        return Files.isRegularFile(file, LinkOption.NOFOLLOW_LINKS) && (SeekBarPlan.isSheet(name)
                || name.equals(SeekBarPlan.WEB_VTT) || name.equals(UNFINISHED_WEB_VTT));
    }

    private static void delete(List<Path> files) throws IOException {
        for (Path file : files) {
            Files.deleteIfExists(file);
        }
    }

    @Override
    public void run(Ending ending, BooleanSupplier isAbandoned) throws FFmpegRun.UnfinishedException {
        if (ending == Ending.STOPPED) {
            LOG.debug("The previews in {} were stopped before they were complete.", plan.folder());
            return;
        }
        try {
            checkSheets();
            Path unfinished = plan.folder().resolve(UNFINISHED_WEB_VTT);
            Files.writeString(unfinished, plan.webVtt());
            Files.move(unfinished, plan.folder().resolve(SeekBarPlan.WEB_VTT), StandardCopyOption.ATOMIC_MOVE);
        } catch (IOException e) {
            failed();
            throw new FFmpegRun.UnfinishedException("FFmpeg did its part, but the previews couldn't be completed: " + e
                    + "\nCheck the free space, and that no other program uses the folder. Then run it again.", e);
        } catch (FFmpegRun.UnfinishedException e) {
            failed();
            throw e;
        }
    }

    /** FFmpeg can end well although it could make no picture, or not write all of it. */
    private void checkSheets() throws IOException, FFmpegRun.UnfinishedException {
        for (Path sheet : plan.sheets()) {
            if (!Files.exists(sheet)) {
                throw new FFmpegRun.UnfinishedException("FFmpeg could read no picture for the previews."
                        + (plan.settings().exact() ? " The film may be damaged."
                                : " Call exact() if the film has no key frames."), null);
            }
            if (!isComplete(sheet)) {
                throw new FFmpegRun.UnfinishedException("FFmpeg could not write \"" + sheet + "\" completely. Check the"
                        + " free space, and run it again.", null);
            }
        }
    }

    private static boolean isComplete(Path sheet) throws IOException {
        try (RandomAccessFile file = new RandomAccessFile(sheet.toFile(), READ_ONLY)) {
            if (file.length() < Short.BYTES) {
                return false;
            }
            file.seek(file.length() - Short.BYTES);
            return file.readUnsignedShort() == END_OF_JPEG;
        }
    }

    /** Only what this run can have made: with overwrite(), the next run replaces it anyway. */
    @Override
    public void failed() {
        if (!plan.settings().deletesOnFailure() || plan.settings().overwrites()) {
            return;
        }
        try {
            delete(filesIn(plan.folder()).stream().filter(SeekBarCompletion::isPreview).toList());
        } catch (IOException e) {
            LOG.warn("Could not delete the previews in {}, which a failed run had begun.", plan.folder(), e);
        }
    }

    @Override
    public void close() {
        lock.close();
    }
}
