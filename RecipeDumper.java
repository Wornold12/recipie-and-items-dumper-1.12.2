package com.recipedumper;

import net.minecraft.command.CommandBase;
import net.minecraft.command.ICommandSender;
import net.minecraft.server.MinecraftServer;
import net.minecraft.util.text.TextComponentString;
import net.minecraftforge.client.ClientCommandHandler;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.fml.common.event.FMLInitializationEvent;

@Mod(modid = "recipedumper", name = "Recipe Dumper", version = "1.0",
        clientSideOnly = true, dependencies = "required-after:jei", acceptableRemoteVersions = "*")
public class RecipeDumper {

    @Mod.EventHandler
    public void init(FMLInitializationEvent event) {
        ClientCommandHandler.instance.registerCommand(new CommandBase() {
            @Override public String getName() { return "dumpall"; }
            @Override public String getUsage(ICommandSender s) { return "/dumpall"; }
            @Override public int getRequiredPermissionLevel() { return 0; }

            @Override
            public void execute(MinecraftServer server, ICommandSender sender, String[] args) {
                sender.sendMessage(new TextComponentString("Дамп пошел, игра зависнет на пару минут..."));
                try {
                    sender.sendMessage(new TextComponentString(new Dumper().run()));
                } catch (Throwable t) {
                    t.printStackTrace();
                    sender.sendMessage(new TextComponentString("Ошибка: " + t + " (смотри latest.log)"));
                }
            }
        });
        ClientCommandHandler.instance.registerCommand(new CommandBase() {
            @Override public String getName() { return "dumpicons"; }
            @Override public String getUsage(ICommandSender s) { return "/dumpicons"; }
            @Override public int getRequiredPermissionLevel() { return 0; }

            @Override
            public void execute(MinecraftServer server, ICommandSender sender, String[] args) {
                IconDumper.start(sender);
            }
        });
    }
}
