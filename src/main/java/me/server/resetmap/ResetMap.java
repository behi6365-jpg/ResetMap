
package me.server.resetmap;

import org.bukkit.Bukkit;
import org.bukkit.World;
import org.bukkit.WorldCreator;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.plugin.java.JavaPlugin;

import java.io.IOException;
import java.nio.file.*;
import java.util.Comparator;
import java.util.List;

public class ResetMap extends JavaPlugin {

    private List<String> worlds;

    @Override
    public void onEnable() {
        saveDefaultConfig();
        worlds = getConfig().getStringList("worlds");

        if (worlds.isEmpty()) {
            worlds = List.of("world");
        }

        getLogger().info("ResetMap enabled!");
    }

    @Override
    public boolean onCommand(
            CommandSender sender,
            Command command,
            String label,
            String[] args) {

        if (!sender.hasPermission("resetmap.admin")) {
            sender.sendMessage("§cNo permission!");
            return true;
        }

        if (args.length == 1 && args[0].equalsIgnoreCase("help")) {
            sender.sendMessage("§6/resetmap save §7- Save original maps");
            sender.sendMessage("§6/resetmap §7- Restore saved maps");
            return true;
        }

        if (args.length == 1 && args[0].equalsIgnoreCase("save")) {
            saveMaps(sender);
            return true;
        }

        if (args.length != 0) {
            sender.sendMessage("§cUsage: /resetmap [save|help]");
            return true;
        }

        resetMaps(sender);
        return true;
    }

    private Path worldPath(String name) {
        return Bukkit.getWorldContainer().toPath()
                .resolve(name).normalize();
    }

    private Path backupPath(String name) {
        return getDataFolder().toPath()
                .resolve("backups").resolve(name).normalize();
    }

    private boolean validName(String name) {
        return name.matches("[a-zA-Z0-9_-]+");
    }

    private boolean prepare(CommandSender sender) {
        for (String name : worlds) {
            if (!validName(name)) {
                sender.sendMessage("§cInvalid world name: " + name);
                return false;
            }

            World world = Bukkit.getWorld(name);

            if (world == null) {
                sender.sendMessage("§cWorld not loaded: " + name);
                return false;
            }

            if (!world.getPlayers().isEmpty()) {
                sender.sendMessage("§cPlayers must leave: " + name);
                return false;
            }
        }
        return true;
    }

    private void saveMaps(CommandSender sender) {
        if (!prepare(sender)) return;

        try {
            for (String name : worlds) {
                World world = Bukkit.getWorld(name);
                world.save();

                Path source = worldPath(name);
                Path backup = backupPath(name);

                if (!Bukkit.unloadWorld(world, true)) {
                    throw new IOException("Cannot unload " + name);
                }

                deleteDirectory(backup);
                copyDirectory(source, backup);

                Bukkit.createWorld(new WorldCreator(name));
            }

            sender.sendMessage("§aAll map backups saved!");
        } catch (Exception e) {
            getLogger().severe("Backup error: " + e);
            sender.sendMessage("§cBackup failed! Check console.");
        }
    }

    private void resetMaps(CommandSender sender) {
        if (!prepare(sender)) return;

        for (String name : worlds) {
            if (!Files.isDirectory(backupPath(name))) {
                sender.sendMessage("§cMissing backup: " + name);
                return;
            }
        }

        sender.sendMessage("§eStarting map reset...");

        try {
            for (String name : worlds) {
                World world = Bukkit.getWorld(name);
                world.save();

                if (!Bukkit.unloadWorld(world, true)) {
                    throw new IOException("Cannot unload " + name);
                }
            }

            for (String name : worlds) {
                Path source = worldPath(name);
                Path backup = backupPath(name);
                Path old = source.resolveSibling(name + ".reset-old");

                deleteDirectory(old);
                moveDirectory(source, old);

                try {
                    copyDirectory(backup, source);
                } catch (Exception e) {
                    deleteDirectory(source);
                    moveDirectory(old, source);
                    throw e;
                }
            }

            for (String name : worlds) {
                if (Bukkit.createWorld(new WorldCreator(name)) == null) {
                    throw new IOException("Cannot reload " + name);
                }
            }

            for (String name : worlds) {
                deleteDirectory(
                    worldPath(name).resolveSibling(name + ".reset-old")
                );
            }

            sender.sendMessage("§aAll maps restored successfully!");

        } catch (Exception e) {
            getLogger().severe("Reset error: " + e);
            sender.sendMessage(
                "§cReset failed! Stop the server and restore from backup."
            );
        }
    }

    private void moveDirectory(Path source, Path target)
            throws IOException {
        try {
            Files.move(source, target, StandardCopyOption.ATOMIC_MOVE);
        } catch (AtomicMoveNotSupportedException e) {
            Files.move(source, target);
        }
    }

    private void copyDirectory(Path source, Path target)
            throws IOException {

        if (!Files.isDirectory(source)) {
            throw new IOException("World folder missing: " + source);
        }

        Files.walkFileTree(source, new SimpleFileVisitor<>() {
            @Override
            public FileVisitResult preVisitDirectory(
                    Path dir,
                    java.nio.file.attribute.BasicFileAttributes attrs)
                    throws IOException {
                Files.createDirectories(
                    target.resolve(source.relativize(dir))
                );
                return FileVisitResult.CONTINUE;
            }

            @Override
            public FileVisitResult visitFile(
                    Path file,
                    java.nio.file.attribute.BasicFileAttributes attrs)
                    throws IOException {
                Files.copy(
                    file,
                    target.resolve(source.relativize(file)),
                    StandardCopyOption.REPLACE_EXISTING,
                    StandardCopyOption.COPY_ATTRIBUTES
                );
                return FileVisitResult.CONTINUE;
            }
        });
    }

    private void deleteDirectory(Path path) throws IOException {
        if (!Files.exists(path)) return;

        try (var stream = Files.walk(path)) {
            for (Path item : stream.sorted(
                    Comparator.reverseOrder()).toList()) {
                Files.delete(item);
            }
        }
    }
}
