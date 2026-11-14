package com.tacz.guns.util;

import com.google.common.collect.Lists;
import com.google.common.collect.Sets;
import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.tacz.guns.GunMod;
import net.neoforged.fml.ModList;
import net.neoforged.fml.jarcontents.JarContents;
import net.neoforged.fml.loading.FMLPaths;
import net.neoforged.neoforgespi.locating.IModFile;
import org.apache.commons.io.FileUtils;
import org.apache.commons.io.comparator.LastModifiedFileComparator;
import org.apache.commons.io.filefilter.TrueFileFilter;

import javax.annotation.Nullable;
import java.io.*;
import java.net.JarURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.nio.file.attribute.BasicFileAttributes;
import java.nio.file.attribute.FileTime;
import java.text.SimpleDateFormat;
import java.time.Instant;
import java.util.*;
import java.util.jar.JarEntry;
import java.util.jar.JarFile;
import java.util.stream.Stream;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

public final class GetJarResources {
    /**
     * 打包时间会影响压缩包的哈希值，故直接指定时间
     * <p>
     * 此时间为 TaCZ 第一笔提交时间
     */
    private static final Instant BACKUP_TIME = Instant.parse("2024-02-26T12:28:08.000Z");
    private static final Path BACKUP_PATH = Paths.get("config", GunMod.MOD_ID, "backup");
    private static final SimpleDateFormat BACKUP_DATE_FORMAT = new SimpleDateFormat("yyyyMMdd-HHmmss");
    private static final int MAX_BACKUP_COUNT = 10;
    private static final String EXPORT_STATE_FILE_NAME = ".export-state.json";
    private static final int EXPORT_STATE_VERSION = 1;
    private static final Gson EXPORT_STATE_GSON = new GsonBuilder().setPrettyPrinting().create();

    private GetJarResources() {
    }

    /**
     * 复制本模组的文件到指定文件夹。将强行覆盖原文件。
     *
     * @param srcPath jar 中的源文件地址
     * @param root    想要复制到的根目录
     * @param path    复制后的路径
     */
    public static void copyModFile(String srcPath, Path root, String path) {
        URL url = GunMod.class.getResource(srcPath);
        try {
            if (url != null) {
                FileUtils.copyURLToFile(url, root.resolve(path).toFile());
            }
        } catch (IOException e) {
            e.printStackTrace();
        }
    }

    /**
     * 按 TACZ 版本和内置资源指纹按需导出文件夹；覆盖前备份，未变化时跳过。
     *
     * @param srcPath jar 中的源文件地址
     * @param root    想要复制到的根目录
     * @param path    复制后的路径
     */
    public static void copyModDirectory(Class<?> resourceClass, String srcPath, Path root, String path) {
        // M63: 26.3 的 dev（MDG）与生产都由 FML 的 per-mod JarContents 提供资源。
        // Class.getResource 在 ModuleLayer 下拿不到 assets 目录，表现为「静默失败」：
        // 日志里连 "Exporting resource pack" 都不打印，run/tacz 保持空目录，
        // 随后 GunPackLoader 报 "Found 0 possible gunpack(s)" —— 于是没有枪可拿，
        // ScopePass.record 永远不会触发。这里优先走 JarContents，保留 getResource 回退。
        if (copyModDirectoryFromContents(srcPath, root, path)) {
            return;
        }
        URL url = resourceClass.getResource(srcPath);
        try {
            if (url != null) {
                exportFolderIfChanged(resourceClass, srcPath, url, root, path);
            } else {
                GunMod.LOGGER.warn("Cannot resolve mod resource {} via JarContents or Class.getResource; "
                        + "the default gun pack will not be exported", srcPath);
            }
        } catch (IOException e) {
            GunMod.LOGGER.error("Failed to export mod resource {}", srcPath, e);
        }
    }

    /**
     * 走 {@link JarContents} 导出目录。返回 {@code false} 表示「这条路径不适用」
     * （拿不到 mod 文件、或该前缀下没有资源），调用方应回退到 {@code Class.getResource}。
     */
    private static boolean copyModDirectoryFromContents(String srcPath, Path root, String path) {
        JarContents contents = getModContents();
        if (contents == null) {
            return false;
        }
        String prefix = srcPath.startsWith("/") ? srcPath.substring(1) : srcPath;

        // 指纹里带上文件大小：只看路径列表的话，「只改内容、不改文件名」不会触发重导
        // （M63 改 gunpack.meta.json 的依赖范围时就踩过这个）。
        List<String> relativePaths = new ArrayList<>();
        contents.visitContent(prefix, (resourcePath, resource) -> {
            String relative = normalizeContentPath(resourcePath, prefix);
            if (relative.isEmpty()) {
                return;
            }
            long size = -1L;
            try {
                size = resource.attributes().size();
            } catch (Exception ignored) {
                // 拿不到大小就退化为纯路径指纹
            }
            relativePaths.add(relative + "|" + size);
        });
        if (relativePaths.isEmpty()) {
            return false;
        }
        Collections.sort(relativePaths);

        String stateKey = GunMod.MOD_ID + "|" + prefix + "|" + path;
        String fingerprint = fingerprintOfContents(contents, prefix, relativePaths);
        ExportStateFile stateFile = readExportState(root);
        Path targetPath = root.resolve(path);
        if (Files.isDirectory(targetPath) && fingerprint.equals(stateFile.entries.get(stateKey))) {
            GunMod.LOGGER.debug("Skipping unchanged exported resource {}", targetPath);
            return true;
        }

        GunMod.LOGGER.info("Exporting resource pack {} to {} ({} files, via JarContents)",
                srcPath, targetPath, relativePaths.size());
        try {
            if (Files.isDirectory(targetPath)) {
                backupFiles(targetPath);
                deleteFiles(targetPath);
            } else if (Files.exists(targetPath)) {
                Files.delete(targetPath);
            }
            Files.createDirectories(targetPath);
            contents.visitContent(prefix, (resourcePath, resource) -> {
                String relative = normalizeContentPath(resourcePath, prefix);
                if (relative.isEmpty()) {
                    return;
                }
                Path target = targetPath.resolve(relative);
                try {
                    Files.createDirectories(target.getParent());
                    try (InputStream inputStream = resource.open()) {
                        Files.copy(inputStream, target, StandardCopyOption.REPLACE_EXISTING);
                    }
                } catch (IOException exception) {
                    throw new UncheckedIOException(exception);
                }
            });
            stateFile.version = EXPORT_STATE_VERSION;
            stateFile.entries.put(stateKey, fingerprint);
            writeExportState(root, stateFile);
            return true;
        } catch (IOException | UncheckedIOException exception) {
            // 已经尝试过 JarContents，不再回退（回退也拿不到资源，且会重复备份）。
            GunMod.LOGGER.error("Failed to export resource pack {} via JarContents", srcPath, exception);
            return true;
        }
    }

    /** {@code visitContent} 给的路径可能是完整路径也可能是相对路径，两种都归一化成相对前缀的路径。 */
    private static String normalizeContentPath(String resourcePath, String prefix) {
        String normalized = resourcePath.replace('\\', '/');
        if (normalized.endsWith("/")) {
            return "";
        }
        if (normalized.equals(prefix)) {
            return "";
        }
        if (normalized.startsWith(prefix + "/")) {
            return normalized.substring(prefix.length() + 1);
        }
        return normalized;
    }

    private static String fingerprintOfContents(JarContents contents, String prefix, List<String> relativePaths) {
        StringBuilder builder = new StringBuilder();
        builder.append("prefix|").append(prefix).append('\n');
        builder.append("mod-version|")
                .append(ModList.get().getModFileById(GunMod.MOD_ID).versionString()).append('\n');
        contents.getChecksum().ifPresent(checksum -> builder.append("checksum|").append(checksum).append('\n'));
        for (String relative : relativePaths) {
            builder.append(relative).append('\n');
        }
        return Md5Utils.md5Hex(builder.toString().getBytes(StandardCharsets.UTF_8));
    }

    @Nullable
    private static JarContents getModContents() {
        return ModList.get().getModContainerById(GunMod.MOD_ID)
                .map(container -> container.getModInfo().getOwningFile().getFile())
                .map(IModFile::getContents)
                .orElse(null);
    }

    /**
     * 按 TACZ 版本和内置资源指纹按需导出文件夹；覆盖前备份，未变化时跳过。
     *
     * @param srcPath jar 中的源文件地址
     * @param root    想要复制到的根目录
     * @param path    复制后的路径
     */
    public static void copyModDirectory(String srcPath, Path root, String path) {
        copyModDirectory(GunMod.class, srcPath, root, path);
    }

    @Nullable
    public static InputStream readModFile(String filePath) {
        URL url = GunMod.class.getResource(filePath);
        try {
            if (url != null) {
                return url.openStream();
            }
        } catch (IOException e) {
            e.printStackTrace();
        }
        return null;
    }

    private static void exportFolderIfChanged(Class<?> resourceClass, String srcPath, URL sourceUrl, Path root, String path) throws IOException {
        String stateKey = getExportStateKey(resourceClass, srcPath, path);
        String sourceFingerprint = calculateSourceFingerprint(sourceUrl);
        ExportStateFile stateFile = readExportState(root);
        Path targetPath = root.resolve(path);
        String previousFingerprint = stateFile.entries.get(stateKey);
        if (Files.isDirectory(targetPath) && sourceFingerprint.equals(previousFingerprint)) {
            GunMod.LOGGER.debug("Skipping unchanged exported resource {}", targetPath);
            return;
        }

        GunMod.LOGGER.info("Exporting resource pack {} to {}", srcPath, targetPath);
        copyFolder(sourceUrl, targetPath);
        stateFile.version = EXPORT_STATE_VERSION;
        stateFile.entries.put(stateKey, sourceFingerprint);
        writeExportState(root, stateFile);
    }

    private static String getExportStateKey(Class<?> resourceClass, String srcPath, String path) {
        return resourceClass.getName() + "|" + srcPath + "|" + path;
    }

    private static ExportStateFile readExportState(Path root) {
        Path statePath = root.resolve(EXPORT_STATE_FILE_NAME);
        if (!Files.isRegularFile(statePath)) {
            return new ExportStateFile();
        }
        try (Reader reader = Files.newBufferedReader(statePath, StandardCharsets.UTF_8)) {
            ExportStateFile state = EXPORT_STATE_GSON.fromJson(reader, ExportStateFile.class);
            if (state == null || state.version != EXPORT_STATE_VERSION || state.entries == null) {
                return new ExportStateFile();
            }
            return state;
        } catch (Exception exception) {
            GunMod.LOGGER.warn("Failed to read export state from {}, forcing full export", statePath, exception);
            return new ExportStateFile();
        }
    }

    private static void writeExportState(Path root, ExportStateFile stateFile) throws IOException {
        Files.createDirectories(root);
        Path statePath = root.resolve(EXPORT_STATE_FILE_NAME);
        try (Writer writer = Files.newBufferedWriter(statePath, StandardCharsets.UTF_8,
                StandardOpenOption.CREATE, StandardOpenOption.TRUNCATE_EXISTING, StandardOpenOption.WRITE)) {
            EXPORT_STATE_GSON.toJson(stateFile, writer);
        }
    }

    private static String calculateSourceFingerprint(URL sourceUrl) throws IOException {
        List<String> lines = "jar".equals(sourceUrl.getProtocol())
                ? collectJarFingerprintLines(sourceUrl)
                : collectPathFingerprintLines(resolveSourcePath(sourceUrl));
        lines.add("mod-version|" + ModList.get().getModFileById(GunMod.MOD_ID).versionString());
        Collections.sort(lines);
        return Md5Utils.md5Hex(String.join("\n", lines).getBytes(StandardCharsets.UTF_8));
    }

    private static List<String> collectPathFingerprintLines(Path sourceRoot) throws IOException {
        List<String> lines = new ArrayList<>();
        try (Stream<Path> stream = Files.walk(sourceRoot, Integer.MAX_VALUE)) {
            stream.filter(Files::isRegularFile).forEach(path -> {
                try {
                    BasicFileAttributes attributes = Files.readAttributes(path, BasicFileAttributes.class);
                    String relativePath = sourceRoot.relativize(path).toString().replace('\\', '/');
                    lines.add(relativePath + "|" + attributes.size() + "|" + attributes.lastModifiedTime().toMillis());
                } catch (IOException exception) {
                    throw new UncheckedIOException(exception);
                }
            });
        } catch (UncheckedIOException exception) {
            throw exception.getCause();
        }
        return lines;
    }

    private static List<String> collectJarFingerprintLines(URL sourceUrl) throws IOException {
        JarURLConnection connection = (JarURLConnection) sourceUrl.openConnection();
        connection.setUseCaches(false);
        String rootEntry = normalizeDirectoryEntryName(connection.getEntryName());
        List<String> lines = new ArrayList<>();
        try (JarFile jarFile = connection.getJarFile()) {
            Enumeration<JarEntry> entries = jarFile.entries();
            while (entries.hasMoreElements()) {
                JarEntry entry = entries.nextElement();
                if (entry.isDirectory() || !entry.getName().startsWith(rootEntry)) {
                    continue;
                }
                String relativePath = entry.getName().substring(rootEntry.length());
                if (relativePath.isEmpty()) {
                    continue;
                }
                lines.add(relativePath + "|" + entry.getSize() + "|" + entry.getTime() + "|" + entry.getCrc());
            }
        }
        return lines;
    }

    private static void copyFolder(URL sourceUrl, Path targetPath) throws IOException {
        if (Files.isDirectory(targetPath)) {
            // 备份原文件夹
            backupFiles(targetPath);
            // 删掉原文件夹，达到强行覆盖的效果
            deleteFiles(targetPath);
        } else if (Files.exists(targetPath)) {
            Files.delete(targetPath);
        }

        if ("jar".equals(sourceUrl.getProtocol())) {
            copyJarProtocolFolder(sourceUrl, targetPath);
        } else {
            copyPathBackedFolder(resolveSourcePath(sourceUrl), targetPath);
        }
    }

    private static void copyPathBackedFolder(Path sourceRoot, Path targetPath) throws IOException {
        Files.createDirectories(targetPath);
        try (Stream<Path> stream = Files.walk(sourceRoot, Integer.MAX_VALUE)) {
            stream.forEach(source -> {
                Path target = targetPath.resolve(sourceRoot.relativize(source).toString());
                try {
                    if (Files.isDirectory(source)) {
                        Files.createDirectories(target);
                    } else {
                        Files.createDirectories(target.getParent());
                        Files.copy(source, target, StandardCopyOption.REPLACE_EXISTING);
                    }
                } catch (IOException exception) {
                    throw new UncheckedIOException(exception);
                }
            });
        } catch (UncheckedIOException exception) {
            throw exception.getCause();
        }
    }

    private static void copyJarProtocolFolder(URL sourceUrl, Path targetPath) throws IOException {
        JarURLConnection connection = (JarURLConnection) sourceUrl.openConnection();
        connection.setUseCaches(false);
        String rootEntry = normalizeDirectoryEntryName(connection.getEntryName());
        Files.createDirectories(targetPath);
        try (JarFile jarFile = connection.getJarFile()) {
            Enumeration<JarEntry> entries = jarFile.entries();
            while (entries.hasMoreElements()) {
                JarEntry entry = entries.nextElement();
                if (!entry.getName().startsWith(rootEntry)) {
                    continue;
                }
                String relativePath = entry.getName().substring(rootEntry.length());
                if (relativePath.isEmpty()) {
                    continue;
                }
                Path target = targetPath.resolve(relativePath);
                if (entry.isDirectory()) {
                    Files.createDirectories(target);
                    continue;
                }
                Files.createDirectories(target.getParent());
                try (InputStream inputStream = jarFile.getInputStream(entry)) {
                    Files.copy(inputStream, target, StandardCopyOption.REPLACE_EXISTING);
                }
            }
        }
    }

    private static String normalizeDirectoryEntryName(String entryName) {
        if (entryName == null || entryName.isEmpty()) {
            return "";
        }
        return entryName.endsWith("/") ? entryName : entryName + "/";
    }

    private static Path resolveSourcePath(URL sourceUrl) throws IOException {
        try {
            return Paths.get(sourceUrl.toURI());
        } catch (Exception exception) {
            throw new IOException("Failed to resolve source path " + sourceUrl, exception);
        }
    }

    private static void backupFiles(Path targetPath) throws IOException {
        // 创建子备份文件夹
        String dirName = targetPath.getFileName().toString();
        Path resourcePacksPath = FMLPaths.GAMEDIR.get().resolve("tacz_backup");
        Path backupPath = resourcePacksPath.resolve(dirName);
        if (!Files.isDirectory(backupPath)) {
            Files.createDirectories(backupPath);
        }

        // 检查备份文件数量，超过十个，删除时间最久的
        // 同时得到所有备份的 md5
        Set<String> cacheMd5 = checkOldBackups(backupPath);

        // 先生成一个临时文件
        File tempFile = File.createTempFile(dirName, ".tmp");
        FileTime fileTime = FileTime.from(BACKUP_TIME);

        // 开始写入文件
        try (ZipOutputStream zs = new ZipOutputStream(new FileOutputStream(tempFile));
             Stream<Path> fileWalks = Files.walk(targetPath)) {
            fileWalks.filter(Files::isRegularFile).forEach(path -> {
                String entryPath = targetPath.relativize(path).toString();
                ZipEntry zipEntry = new ZipEntry(entryPath);
                // 防止哈希值不一致，需要指定固定时间
                zipEntry.setLastModifiedTime(fileTime);
                try {
                    zs.putNextEntry(zipEntry);
                    Files.copy(path, zs);
                    zs.closeEntry();
                } catch (IOException e) {
                    GunMod.LOGGER.info("Error in zip file: {}", e.getMessage());
                }
            });
        }

        // 尝试计算哈希值
        try (FileInputStream inputStream = new FileInputStream(tempFile)) {
            String md5Hex = Md5Utils.md5Hex(inputStream);
            // 检查该备份是否存在
            if (cacheMd5.contains(md5Hex)) {
                // 存在的话，那就删掉备份
                tempFile.deleteOnExit();
            } else {
                // 否则把备份文件复制一份
                String dataName = BACKUP_DATE_FORMAT.format(new Date()).toLowerCase(Locale.ENGLISH);
                Path backupZipFilePath = backupPath.resolve(String.format("backup-%s-%s.zip", dataName, md5Hex));
                FileUtils.copyFile(tempFile, backupZipFilePath.toFile());
            }
        }
    }

    private static Set<String> checkOldBackups(Path backupPath) {
        // 临时缓存文件 md5
        Set<String> allMd5Hex = Sets.newHashSet();
        if (!Files.isDirectory(backupPath)) {
            return allMd5Hex;
        }
        try {
            List<File> delFiles = Lists.newArrayList(FileUtils.listFiles(backupPath.toFile(), TrueFileFilter.TRUE, null));
            delFiles.sort(LastModifiedFileComparator.LASTMODIFIED_REVERSE);
            int count = 1;
            for (File file : delFiles) {
                if (count >= MAX_BACKUP_COUNT) {
                    // 超过十个的进行删除
                    GunMod.LOGGER.info("Deleting old backup gun pack {}", file.getName());
                    FileUtils.deleteQuietly(file);
                } else {
                    // 十个以内的，计算 md5，看看有没有重复
                    try (FileInputStream inputStream = new FileInputStream(file)) {
                        allMd5Hex.add(Md5Utils.md5Hex(inputStream));
                    }
                }
                count++;
            }
        } catch (Exception exception) {
            GunMod.LOGGER.error("Error while checking old backup gun pack : {}", exception.getMessage());
        }
        return allMd5Hex;
    }

    private static void deleteFiles(Path targetPath) throws IOException {
        Files.walkFileTree(targetPath, new SimpleFileVisitor<>() {
            // 先去遍历删除文件
            @Override
            public FileVisitResult visitFile(Path file, BasicFileAttributes attrs) throws IOException {
                Files.delete(file);
                return FileVisitResult.CONTINUE;
            }

            // 再去遍历删除目录
            @Override
            public FileVisitResult postVisitDirectory(Path dir, IOException exc) throws IOException {
                Files.delete(dir);
                return FileVisitResult.CONTINUE;
            }
        });
    }

    private static final class ExportStateFile {
        private int version = EXPORT_STATE_VERSION;
        private Map<String, String> entries = new HashMap<>();
    }
}
