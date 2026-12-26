package com.dwurdy.dawnmine.command;

import com.dwurdy.dawnmine.Dawnmine;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.server.permission.PermissionAPI;
import net.neoforged.neoforge.server.permission.events.PermissionGatherEvent;
import net.neoforged.neoforge.server.permission.nodes.PermissionNode;
import net.neoforged.neoforge.server.permission.nodes.PermissionTypes;

/**
 * The permission nodes a permissions mod such as LuckPerms can grant or take away. Without one,
 * operators are staff and everyone may enter and travel.
 */
public final class Permissions {
    /** All staff commands, the staff view of the others, and staff messages. */
    private static final PermissionNode<Boolean> ADMIN = new PermissionNode<>(Dawnmine.MOD_ID, "admin",
            PermissionTypes.BOOLEAN, (player, id, context) -> player != null && player.hasPermissions(Commands.LEVEL_GAMEMASTERS));
    /** Entering the mine, by command or lodestone. */
    private static final PermissionNode<Boolean> ENTER = new PermissionNode<>(Dawnmine.MOD_ID, "enter",
            PermissionTypes.BOOLEAN, (player, id, context) -> true);
    /** Travel to checkpoints by command. */
    private static final PermissionNode<Boolean> CHECKPOINT = new PermissionNode<>(Dawnmine.MOD_ID, "checkpoint",
            PermissionTypes.BOOLEAN, (player, id, context) -> true);

    private Permissions() { }

    public static void register() {
        NeoForge.EVENT_BUS.addListener((PermissionGatherEvent.Nodes event) -> event.addNodes(ADMIN, ENTER, CHECKPOINT));
    }

    /** A player's own node decides. The console, command blocks and '/execute as' from either go by
     * their operator level. */
    public static boolean isAdmin(CommandSourceStack src) {
        boolean operator = src.hasPermission(Commands.LEVEL_GAMEMASTERS);
        if (!(src.getEntity() instanceof ServerPlayer player)) return operator;
        return isAdmin(player) || operator && !player.hasPermissions(Commands.LEVEL_GAMEMASTERS);
    }

    public static boolean isAdmin(ServerPlayer player) {
        return PermissionAPI.getPermission(player, ADMIN);
    }

    public static boolean mayEnter(ServerPlayer player) {
        return PermissionAPI.getPermission(player, ENTER);
    }

    public static boolean mayTravel(ServerPlayer player) {
        return PermissionAPI.getPermission(player, CHECKPOINT);
    }
}
