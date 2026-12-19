package pl.autoevent;

import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.command.v2.ClientCommandManager;
import net.fabricmc.fabric.api.client.command.v2.ClientCommandRegistrationCallback;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;

public class AutoEventMod implements ClientModInitializer {

    @Override
    public void onInitializeClient() {
        ClientTickEvents.END_CLIENT_TICK.register(Bot::tick);

        ClientCommandRegistrationCallback.EVENT.register((dispatcher, registryAccess) -> {
            // /start
            dispatcher.register(ClientCommandManager.literal("start").executes(ctx -> {
                Bot.cmdStart();
                return 1;
            }));

            // /stop
            dispatcher.register(ClientCommandManager.literal("stop").executes(ctx -> {
                Bot.cmdStop();
                return 1;
            }));

            // /odkladanie        -> odloz teraz
            // /odkladanie on|off -> czy bot po smierci ma odkladac zdobyte rzeczy do enderchesta
            dispatcher.register(ClientCommandManager.literal("odkladanie")
                    .executes(ctx -> {
                        Bot.cmdDeposit();
                        return 1;
                    })
                    .then(ClientCommandManager.literal("on").executes(ctx -> {
                        Bot.cmdDepositMode(true);
                        return 1;
                    }))
                    .then(ClientCommandManager.literal("off").executes(ctx -> {
                        Bot.cmdDepositMode(false);
                        return 1;
                    }))
                    .then(ClientCommandManager.literal("of").executes(ctx -> {
                        Bot.cmdDepositMode(false);
                        return 1;
                    })));

            // /auto eat on | off | of
            dispatcher.register(ClientCommandManager.literal("auto")
                    .then(ClientCommandManager.literal("eat")
                            .then(ClientCommandManager.literal("on").executes(ctx -> {
                                Bot.cmdAutoEat(true);
                                return 1;
                            }))
                            .then(ClientCommandManager.literal("off").executes(ctx -> {
                                Bot.cmdAutoEat(false);
                                return 1;
                            }))
                            .then(ClientCommandManager.literal("of").executes(ctx -> {
                                Bot.cmdAutoEat(false);
                                return 1;
                            }))));

            // /autoevent mobs hostile | all   (domyslnie: hostile)
            dispatcher.register(ClientCommandManager.literal("autoevent")
                    .then(ClientCommandManager.literal("mobs")
                            .then(ClientCommandManager.literal("hostile").executes(ctx -> {
                                Bot.cmdMobs(true);
                                return 1;
                            }))
                            .then(ClientCommandManager.literal("all").executes(ctx -> {
                                Bot.cmdMobs(false);
                                return 1;
                            }))));
        });
    }
}
