package com.recipedumper;

import mezz.jei.api.IJeiRuntime;
import mezz.jei.api.IModPlugin;
import mezz.jei.api.IModRegistry;
import mezz.jei.api.JEIPlugin;
import mezz.jei.api.ingredients.IIngredientRegistry;

@JEIPlugin
public class DumpPlugin implements IModPlugin {
    static IJeiRuntime runtime;
    static IIngredientRegistry ingredients;

    @Override
    public void register(IModRegistry registry) {
        ingredients = registry.getIngredientRegistry();
    }

    @Override
    public void onRuntimeAvailable(IJeiRuntime r) {
        runtime = r;
    }
}
