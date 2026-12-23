package com.metopsis.cli.protocol;

import java.io.IOException;
import java.nio.file.FileAlreadyExistsException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.attribute.AclEntry;
import java.nio.file.attribute.AclEntryFlag;
import java.nio.file.attribute.AclEntryPermission;
import java.nio.file.attribute.AclEntryType;
import java.nio.file.attribute.AclFileAttributeView;
import java.nio.file.attribute.FileAttribute;
import java.nio.file.attribute.PosixFileAttributeView;
import java.nio.file.attribute.PosixFilePermission;
import java.nio.file.attribute.PosixFilePermissions;
import java.nio.file.attribute.UserPrincipal;
import java.util.EnumSet;
import java.util.List;
import java.util.Set;

/**
 * A folder that nobody but the user can enter. Whoever can connect to the service can read and write every file of the
 * user through it, so this protects all of them.
 */
public final class PrivateFolder {

    private static final String USER_NAME = "user.name";
    private static final Set<PosixFilePermission> OWNER_ONLY = PosixFilePermissions.fromString("rwx------");

    private static final Set<PosixFilePermission> FILE_OF_OWNER_ONLY = PosixFilePermissions.fromString("rw-------");

    private PrivateFolder() {}

    /** Creates the folder if it is missing, and makes sure that nobody else has access. */
    public static void prepare(Path folder) throws IOException {
        if (!Files.exists(folder, LinkOption.NOFOLLOW_LINKS)) {
            if (folder.getParent() != null) {
                Files.createDirectories(folder.getParent());
            }
            create(folder);
        }
        check(folder);
    }

    private static void create(Path folder) throws IOException {
        try {
            if (hasAccessLists(folder.getParent())) {
                Files.createDirectory(folder, accessListFor(userOf(folder)));
            } else {
                Files.createDirectory(folder, PosixFilePermissions.asFileAttribute(OWNER_ONLY));
            }
        } catch (FileAlreadyExistsException e) {
            // Another start was faster. The check that follows decides.
        }
    }

    /** Makes sure that this is a folder of the user and that nobody else has access. */
    public static void check(Path folder) throws IOException {
        if (!Files.isDirectory(folder, LinkOption.NOFOLLOW_LINKS)) {
            throw new UnsafeFolderException(folder);
        }
        UserPrincipal user = userOf(folder);
        boolean isPrivate = hasAccessLists(folder)
                ? Files.getFileAttributeView(folder, AclFileAttributeView.class, LinkOption.NOFOLLOW_LINKS).getAcl()
                        .stream()
                        .filter(entry -> entry.type() == AclEntryType.ALLOW)
                        .allMatch(entry -> entry.principal().equals(user))
                : OWNER_ONLY.containsAll(Files.getPosixFilePermissions(folder, LinkOption.NOFOLLOW_LINKS));
        if (!isPrivate || !Files.getOwner(folder, LinkOption.NOFOLLOW_LINKS).equals(user)) {
            throw new UnsafeFolderException(folder);
        }
    }

    /** How to create a file in it that stays private when it is copied. On Windows, copies follow their new folder. */
    public static FileAttribute<?>[] forNewFileIn(Path folder) {
        return hasAccessLists(folder)
                ? new FileAttribute<?>[0]
                : new FileAttribute<?>[] {PosixFilePermissions.asFileAttribute(FILE_OF_OWNER_ONLY)};
    }

    private static boolean hasAccessLists(Path folder) {
        return Files.getFileAttributeView(folder, PosixFileAttributeView.class) == null;
    }

    private static UserPrincipal userOf(Path folder) throws IOException {
        return folder.getFileSystem()
                .getUserPrincipalLookupService()
                .lookupPrincipalByName(System.getProperty(USER_NAME));
    }

    /** Also for everything that is created in the folder. */
    private static FileAttribute<List<AclEntry>> accessListFor(UserPrincipal user) {
        List<AclEntry> entries = List.of(AclEntry.newBuilder()
                .setType(AclEntryType.ALLOW)
                .setPrincipal(user)
                .setPermissions(EnumSet.allOf(AclEntryPermission.class))
                .setFlags(AclEntryFlag.FILE_INHERIT, AclEntryFlag.DIRECTORY_INHERIT)
                .build());
        return new FileAttribute<>() {
            @Override
            public String name() {
                return "acl:acl";
            }

            @Override
            public List<AclEntry> value() {
                return entries;
            }
        };
    }
}
