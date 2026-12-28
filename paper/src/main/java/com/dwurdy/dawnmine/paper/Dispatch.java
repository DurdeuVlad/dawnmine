package com.dwurdy.dawnmine.paper;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Base64;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import net.kyori.adventure.text.Component;
import org.bukkit.Bukkit;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.InvalidConfigurationException;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.inventory.InventoryCloseEvent;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryHolder;
import org.bukkit.inventory.ItemStack;

/**
 * The Foreman's Dispatch: private storage that outlives every run, one file per player in
 * {@code plugins/DawnmineLite/dispatch}. It opens in the hub, on a checkpoint pad and at the surface exit.
 */
final class Dispatch implements Listener {
    private static final int SLOTS = 54;

    /** What one player stores. {@code kept} are stacks this server cannot read; they are never thrown away. */
    private static final class Locker implements InventoryHolder {
        final UUID owner;
        final ItemStack[] items = new ItemStack[SLOTS];
        final List<String> kept = new ArrayList<>();
        Inventory shown;

        Locker(UUID owner) {
            this.owner = owner;
        }

        @Override
        public Inventory getInventory() {
            return shown;
        }
    }

    private final DawnminePlugin plugin;
    private final MineRun run;
    private final SafeZones zones;
    private final File folder;
    private final Map<UUID, Locker> open = new HashMap<>();

    Dispatch(DawnminePlugin plugin, MineRun run, SafeZones zones) {
        this.plugin = plugin;
        this.run = run;
        this.zones = zones;
        folder = new File(plugin.getDataFolder(), "dispatch");
    }

    void open(Player player) {
        if (!run.open()) {
            player.sendPlainMessage(plugin.travel().closed());
            return;
        }
        if (!zones.contains(player.getLocation())) {
            player.sendPlainMessage("Your Dispatch opens in the mine's hub, at any checkpoint you stand on, or on the "
                    + "surface at " + Travel.blockPos(plugin.travel().exit()) + ".");
            return;
        }
        if (open.containsKey(player.getUniqueId())) {
            // A modified client can ask again while it is open: save first, or the old file would copy items.
            player.closeInventory();
        }
        Locker locker;
        try {
            locker = load(player.getUniqueId());
        } catch (IOException | InvalidConfigurationException | IllegalArgumentException e) {
            plugin.getSLF4JLogger().error("The Dispatch of {} cannot be read; the file is left as it is",
                    player.getName(), e);
            player.sendPlainMessage("Your Dispatch could not be opened safely. Please contact a server administrator.");
            return;
        }
        int size = plugin.settings().number("dispatchRows") * 9;
        moveUp(locker.items, size);
        locker.shown = Bukkit.createInventory(locker, size, Component.text("Foreman's Dispatch"));
        locker.shown.setContents(Arrays.copyOf(locker.items, size));
        if (player.openInventory(locker.shown) == null) {
            return; // another plugin said no
        }
        open.put(player.getUniqueId(), locker);
        long hidden = Arrays.stream(locker.items, size, SLOTS).filter(item -> item != null).count();
        if (hidden > 0) {
            player.sendPlainMessage(hidden + " more stack(s) do not fit: this server made the Dispatch smaller. They are "
                    + "kept, and show up here as you make room.");
        }
        if (!locker.kept.isEmpty()) {
            player.sendPlainMessage(locker.kept.size() + " stack(s) in your Dispatch cannot be read by this server. "
                    + "They are kept.");
        }
    }

    /** After an owner made the Dispatch smaller, stacks from the lost rows move into free slots. */
    private static void moveUp(ItemStack[] items, int size) {
        int free = 0;
        for (int from = size; from < SLOTS; from++) {
            while (free < size && items[free] != null) {
                free++;
            }
            if (free < size && items[from] != null) {
                items[free] = items[from];
                items[from] = null;
            }
        }
    }

    @EventHandler
    public void onClose(InventoryCloseEvent event) {
        if (event.getInventory().getHolder(false) instanceof Locker locker && open.remove(locker.owner, locker)) {
            save(locker);
            // Both sides of a move reach the disk together, so a crash can neither copy nor lose a stack.
            if (event.getPlayer() instanceof Player player) {
                Bukkit.getScheduler().runTask(plugin, player::saveData);
            }
        }
    }

    /** Twice a second: whoever walked off closes it. Called on the server thread. */
    void tick() {
        for (UUID owner : List.copyOf(open.keySet())) {
            Player player = Bukkit.getPlayer(owner);
            if (player != null && !zones.contains(player.getLocation())) {
                player.closeInventory();
            }
        }
    }

    /** With every world save, and when the server stops. */
    void saveAll() {
        open.values().forEach(this::save);
    }

    private File file(UUID owner) {
        return new File(folder, owner + ".yml");
    }

    private Locker load(UUID owner) throws IOException, InvalidConfigurationException {
        Locker locker = new Locker(owner);
        if (!file(owner).exists()) {
            return locker;
        }
        YamlConfiguration in = new YamlConfiguration();
        in.load(file(owner));
        ConfigurationSection items = in.getConfigurationSection("items");
        List<String> unread = new ArrayList<>(in.getStringList("kept"));
        if (items != null) {
            for (String slot : items.getKeys(false)) {
                String saved = items.getString(slot);
                ItemStack item = read(saved);
                if (item == null) {
                    locker.kept.add(saved);
                } else {
                    locker.items[Integer.parseInt(slot)] = item;
                }
            }
        }
        for (String saved : unread) {
            ItemStack item = read(saved);
            int free = Arrays.asList(locker.items).indexOf(null);
            if (item == null || free < 0) {
                locker.kept.add(saved);
            } else {
                locker.items[free] = item;
            }
        }
        return locker;
    }

    /** Null when this server does not know the item; Minecraft itself updates items of older versions. */
    private ItemStack read(String saved) {
        try {
            return ItemStack.deserializeBytes(Base64.getDecoder().decode(saved));
        } catch (RuntimeException e) {
            plugin.getSLF4JLogger().warn("A stack in a Dispatch cannot be read and is kept as it is", e);
            return null;
        }
    }

    private void save(Locker locker) {
        System.arraycopy(locker.shown.getContents(), 0, locker.items, 0, locker.shown.getSize());
        YamlConfiguration out = new YamlConfiguration();
        for (int slot = 0; slot < SLOTS; slot++) {
            ItemStack item = locker.items[slot];
            if (item != null && !item.isEmpty()) {
                out.set("items." + slot, Base64.getEncoder().encodeToString(item.serializeAsBytes()));
            }
        }
        out.set("kept", locker.kept.isEmpty() ? null : locker.kept);
        File file = file(locker.owner);
        File fresh = new File(folder, locker.owner + ".new");
        try {
            out.save(fresh);
            Files.move(fresh.toPath(), file.toPath(), StandardCopyOption.REPLACE_EXISTING);
        } catch (IOException e) {
            plugin.getSLF4JLogger().error("The Dispatch in {} could not be saved", file, e);
        }
    }
}
