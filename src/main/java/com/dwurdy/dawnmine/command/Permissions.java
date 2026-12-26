package com.dwurdy.dawnmine.command;

import com.dwurdy.dawnmine.Dawnmine;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.server.level.ServerPlayer;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.event.entity.player.PlayerEvent;
import net.minecraftforge.server.permission.PermissionAPI;
import net.minecraftforge.server.permission.events.PermissionGatherEvent;
import net.minecraftforge.server.permission.nodes.PermissionNode;
import net.minecraftforge.server.permission.nodes.PermissionTypes;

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
        MinecraftForge.EVENT_BUS.addListener((PermissionGatherEvent.Nodes event) -> event.addNodes(ADMIN, ENTER, CHECKPOINT));
        MinecraftForge.EVENT_BUS.addListener(EventPriority.LOWEST,
                (PlayerEvent.PlayerLoggedInEvent event) -> correctCommandList(event));
        MinecraftForge.EVENT_BUS.addListener(EventPriority.LOWEST,
                (PlayerEvent.PlayerRespawnEvent event) -> correctCommandList(event));
    }

    /** Joining and respawning players got a command list by operator level, see {@link #check}. Send the
     * right one where that differs. */
    private static void correctCommandList(PlayerEvent event) {
        if (event.getEntity() instanceof ServerPlayer player
                && isAdmin(player) != player.hasPermissions(Commands.LEVEL_GAMEMASTERS)) {
            player.server.getCommands().sendCommands(player);
        }
    }

    /**
     * Asks the permissions mod, except while the player joins or respawns: Minecraft builds the command list
     * before the player is in the world. LuckPerms may not know them yet, and an exception there would keep
     * them off the server.
     */
    private static boolean check(ServerPlayer player, PermissionNode<Boolean> node) {
        return player.isAddedToWorld()
                ? PermissionAPI.getPermission(player, node)
                : node.getDefaultResolver().resolve(player, player.getUUID());
    }

    /** A player's own node decides. The console, command blocks and '/execute as' from either go by
     * their operator level. */
    public static boolean isAdmin(CommandSourceStack src) {
        boolean operator = src.hasPermission(Commands.LEVEL_GAMEMASTERS);
        if (!(src.getEntity() instanceof ServerPlayer player)) return operator;
        return isAdmin(player) || operator && !player.hasPermissions(Commands.LEVEL_GAMEMASTERS);
    }

    public static boolean isAdmin(ServerPlayer player) {
        return check(player, ADMIN);
    }

    public static boolean mayEnter(ServerPlayer player) {
        return check(player, ENTER);
    }

    public static boolean mayTravel(ServerPlayer player) {
        return check(player, CHECKPOINT);
    }
}
