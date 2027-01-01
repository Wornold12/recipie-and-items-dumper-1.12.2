package com.recipedumper;

import com.google.gson.*;
import mezz.jei.api.ingredients.IIngredients;
import mezz.jei.api.ingredients.VanillaTypes;
import mezz.jei.api.recipe.IIngredientType;
import mezz.jei.api.recipe.IRecipeCategory;
import mezz.jei.api.recipe.IRecipeWrapper;
import net.minecraft.creativetab.CreativeTabs;
import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraft.item.crafting.FurnaceRecipes;
import net.minecraft.item.crafting.IRecipe;
import net.minecraft.item.crafting.Ingredient;
import net.minecraft.util.NonNullList;
import net.minecraft.nbt.*;
import net.minecraftforge.common.crafting.IShapedRecipe;
import net.minecraftforge.fluids.Fluid;
import net.minecraftforge.fluids.FluidRegistry;
import net.minecraftforge.fluids.FluidStack;
import net.minecraftforge.fml.common.Loader;
import net.minecraftforge.fml.common.ModContainer;
import net.minecraftforge.fml.common.registry.ForgeRegistries;
import net.minecraftforge.oredict.OreDictionary;

import java.io.*;
import java.lang.reflect.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.*;

class Dumper {
    private final Gson gson = new GsonBuilder().disableHtmlEscaping().serializeSpecialFloatingPointValues().create();
    private final List<String> errors = new ArrayList<>();
    private File dir;

    String run() throws IOException {
        if (DumpPlugin.runtime == null) return "JEI еще не загрузился, зайди в мир и подожди";
        dir = new File(Loader.instance().getConfigDir().getParentFile(), "dumper");
        new File(dir, "recipes").mkdirs();

        JsonArray mods = new JsonArray();
        for (ModContainer m : Loader.instance().getActiveModList()) {
            JsonObject o = new JsonObject();
            o.addProperty("id", m.getModId());
            o.addProperty("name", m.getName());
            o.addProperty("version", m.getVersion());
            mods.add(o);
        }
        write("mods.json", mods);

        int items = dumpItems();
        dumpFluids();
        dumpOreDict();
        int crafting = dumpCrafting();
        dumpFurnace();
        int machines = dumpJei();

        Files.write(new File(dir, "errors.txt").toPath(), errors, StandardCharsets.UTF_8);
        return "Готово: предметов " + items + ", крафтов " + crafting + ", рецептов JEI " + machines
                + ", ошибок " + errors.size() + ". Папка: " + dir.getAbsolutePath();
    }

    private void write(String name, JsonElement json) throws IOException {
        try (Writer w = Files.newBufferedWriter(new File(dir, name).toPath(), StandardCharsets.UTF_8)) {
            gson.toJson(json, w);
        }
    }

    static String ct(ItemStack s) {
        String id = "<" + s.getItem().getRegistryName();
        int meta = s.getMetadata();
        if (meta == OreDictionary.WILDCARD_VALUE) id += ":*";
        else if (meta != 0) id += ":" + meta;
        return id + ">";
    }

    static String icon(ItemStack s) {
        String nbt = s.hasTagCompound() ? "_" + Integer.toHexString(s.getTagCompound().toString().hashCode()) : "";
        return s.getItem().getRegistryName().getResourceDomain() + "/"
                + safe(s.getItem().getRegistryName().getResourcePath()) + "_" + s.getMetadata() + nbt + ".png";
    }

    static String safe(String s) {
        return s.replaceAll("[^a-zA-Z0-9._-]", "_");
    }

    /** NBT в синтаксисе ZenScript для .withTag() */
    private static String zs(NBTBase t) {
        StringJoiner j;
        if (t instanceof NBTTagCompound) {
            j = new StringJoiner(", ", "{", "}");
            for (String k : ((NBTTagCompound) t).getKeySet()) j.add(quote(k) + ": " + zs(((NBTTagCompound) t).getTag(k)));
        } else if (t instanceof NBTTagList) {
            j = new StringJoiner(", ", "[", "]");
            for (NBTBase x : (NBTTagList) t) j.add(zs(x));
        } else if (t instanceof NBTTagString) {
            return quote(((NBTTagString) t).getString());
        } else if (t instanceof NBTTagIntArray) {
            j = new StringJoiner(", ", "[", "] as int[]");
            for (int x : ((NBTTagIntArray) t).getIntArray()) j.add(String.valueOf(x));
        } else if (t instanceof NBTTagByteArray) {
            j = new StringJoiner(", ", "[", "] as byte[]");
            for (byte x : ((NBTTagByteArray) t).getByteArray()) j.add(String.valueOf(x));
        } else if (t instanceof NBTPrimitive) {
            String s = t.toString();
            switch (t.getId()) {
                case 1: return s.substring(0, s.length() - 1) + " as byte";
                case 2: return s.substring(0, s.length() - 1) + " as short";
                case 4: return s.substring(0, s.length() - 1) + " as long";
                case 5: return s.substring(0, s.length() - 1) + " as float";
                case 6: return s.substring(0, s.length() - 1) + " as double";
                default: return s;
            }
        } else {
            return t.toString();
        }
        return j.toString();
    }

    private static String quote(String s) {
        return "\"" + s.replace("\\", "\\\\").replace("\"", "\\\"") + "\"";
    }

    private static JsonObject stack(ItemStack s) {
        JsonObject o = new JsonObject();
        o.addProperty("item", ct(s));
        o.addProperty("count", s.getCount());
        if (s.hasTagCompound()) {
            o.addProperty("nbt", s.getTagCompound().toString());
            o.addProperty("tag", zs(s.getTagCompound()));
        }
        return o;
    }

    private static JsonObject fluid(FluidStack f) {
        JsonObject o = new JsonObject();
        o.addProperty("fluid", "<liquid:" + f.getFluid().getName() + ">");
        o.addProperty("amount", f.amount);
        if (f.tag != null) o.addProperty("nbt", f.tag.toString());
        return o;
    }

    Map<String, ItemStack> collect() {
        Map<String, ItemStack> all = new LinkedHashMap<>();
        for (Item item : ForgeRegistries.ITEMS.getValuesCollection()) {
            try {
                NonNullList<ItemStack> subs = NonNullList.create();
                item.getSubItems(CreativeTabs.SEARCH, subs);
                if (subs.isEmpty()) subs.add(new ItemStack(item));
                for (ItemStack s : subs) add(all, s);
            } catch (Throwable t) {
                errors.add("item " + item.getRegistryName() + ": " + t);
            }
        }
        for (ItemStack s : DumpPlugin.ingredients.getAllIngredients(VanillaTypes.ITEM)) add(all, s);
        all.values().removeIf(s -> String.valueOf(s.getItem().getRegistryName()).matches(COVERS));
        return all;
    }

    private static final String COVERS = "buildcraftsilicon:plug_facade|refinedstorage:(hollow_)?cover|thermaldynamics:cover";

    private int dumpItems() throws IOException {
        Map<String, ItemStack> all = collect();
        JsonArray out = new JsonArray();
        for (ItemStack s : all.values()) {
            try {
                JsonObject o = stack(s);
                o.remove("count");
                o.addProperty("icon", icon(s));
                o.addProperty("name", s.getDisplayName());
                o.addProperty("mod", s.getItem().getRegistryName().getResourceDomain());
                o.addProperty("maxStack", s.getMaxStackSize());
                JsonArray ores = new JsonArray();
                for (int id : OreDictionary.getOreIDs(s)) ores.add(new JsonPrimitive(OreDictionary.getOreName(id)));
                o.add("ores", ores);
                out.add(o);
            } catch (Throwable t) {
                errors.add("item " + s.getItem().getRegistryName() + ": " + t);
            }
        }
        write("items.json", out);
        return out.size();
    }

    private void add(Map<String, ItemStack> map, ItemStack s) {
        if (s == null || s.isEmpty()) return;
        map.put(ct(s) + (s.hasTagCompound() ? s.getTagCompound().toString() : ""), s);
    }

    private void dumpFluids() throws IOException {
        JsonArray out = new JsonArray();
        for (Fluid f : FluidRegistry.getRegisteredFluids().values()) {
            JsonObject o = new JsonObject();
            o.addProperty("fluid", "<liquid:" + f.getName() + ">");
            try {
                o.addProperty("name", f.getLocalizedName(new FluidStack(f, 1000)));
            } catch (Throwable t) {
                errors.add("fluid " + f.getName() + ": " + t);
            }
            out.add(o);
        }
        write("fluids.json", out);
    }

    private void dumpOreDict() throws IOException {
        JsonObject out = new JsonObject();
        for (String name : OreDictionary.getOreNames()) {
            JsonArray a = new JsonArray();
            for (ItemStack s : OreDictionary.getOres(name)) a.add(new JsonPrimitive(ct(s)));
            out.add(name, a);
        }
        write("oredict.json", out);
    }

    private int dumpCrafting() throws IOException {
        JsonArray out = new JsonArray();
        for (IRecipe r : ForgeRegistries.RECIPES.getValuesCollection()) {
            try {
                JsonObject o = new JsonObject();
                o.addProperty("name", String.valueOf(r.getRegistryName()));
                o.addProperty("class", r.getClass().getName());
                boolean shaped = r instanceof IShapedRecipe;
                o.addProperty("shaped", shaped);
                if (shaped) {
                    o.addProperty("width", ((IShapedRecipe) r).getRecipeWidth());
                    o.addProperty("height", ((IShapedRecipe) r).getRecipeHeight());
                }
                JsonArray in = new JsonArray();
                for (Ingredient i : r.getIngredients()) in.add(slot(Arrays.asList((Object[]) i.getMatchingStacks())));
                o.add("inputs", in);
                if (!r.getRecipeOutput().isEmpty()) o.add("output", stack(r.getRecipeOutput()));
                out.add(o);
            } catch (Throwable t) {
                errors.add("crafting " + r.getRegistryName() + ": " + t);
            }
        }
        write("crafting.json", out);
        return out.size();
    }

    private void dumpFurnace() throws IOException {
        JsonArray out = new JsonArray();
        for (Map.Entry<ItemStack, ItemStack> e : FurnaceRecipes.instance().getSmeltingList().entrySet()) {
            JsonObject o = new JsonObject();
            o.add("input", stack(e.getKey()));
            o.add("output", stack(e.getValue()));
            o.addProperty("xp", FurnaceRecipes.instance().getSmeltingExperience(e.getValue()));
            out.add(o);
        }
        write("furnace.json", out);
    }

    /** Все машины: берем то, что моды сами показывают в JEI. */
    @SuppressWarnings({"unchecked", "rawtypes"})
    private int dumpJei() throws IOException {
        int total = 0;
        JsonArray index = new JsonArray();
        List<IRecipeCategory> categories = DumpPlugin.runtime.getRecipeRegistry().getRecipeCategories();
        for (IRecipeCategory cat : categories) {
            try {
                JsonArray recipes = new JsonArray();
                List<IRecipeWrapper> wrappers = DumpPlugin.runtime.getRecipeRegistry().getRecipeWrappers(cat);
                for (IRecipeWrapper w : wrappers) {
                    try {
                        recipes.add(recipe(w));
                    } catch (Throwable t) {
                        errors.add("jei " + cat.getUid() + " " + w.getClass().getName() + ": " + t);
                    }
                }
                String file = "recipes/" + cat.getUid().replaceAll("[^a-zA-Z0-9._-]", "_") + ".json";
                JsonObject o = new JsonObject();
                o.addProperty("id", cat.getUid());
                o.addProperty("title", cat.getTitle());
                o.addProperty("mod", cat.getModName());
                o.addProperty("file", file);
                o.addProperty("count", recipes.size());
                index.add(o);
                write(file, recipes);
                total += recipes.size();
            } catch (Throwable t) {
                errors.add("category " + cat.getUid() + ": " + t);
            }
        }
        write("categories.json", index);
        return total;
    }

    private JsonObject recipe(IRecipeWrapper w) {
        final Map<Class<?>, List<List<Object>>> in = new LinkedHashMap<>();
        final Map<Class<?>, List<List<Object>>> out = new LinkedHashMap<>();
        IIngredients collector = (IIngredients) Proxy.newProxyInstance(
                IIngredients.class.getClassLoader(), new Class<?>[]{IIngredients.class},
                (proxy, method, args) -> {
                    String n = method.getName();
                    if (args == null || args.length == 0) return null;
                    if (!(args[0] instanceof Class) && !(args[0] instanceof IIngredientType)) return null;
                    Class<?> type = args[0] instanceof Class ? (Class<?>) args[0]
                            : ((IIngredientType<?>) args[0]).getIngredientClass();
                    Map<Class<?>, List<List<Object>>> map = n.contains("Input") ? in : out;
                    if (n.startsWith("get")) return map.getOrDefault(type, new ArrayList<>());
                    List<List<Object>> slots = new ArrayList<>();
                    if (n.equals("setInput") || n.equals("setOutput")) {
                        slots.add(new ArrayList<>(Collections.singletonList(args[1])));
                    } else {
                        for (Object element : (List<?>) args[1]) {
                            List<Object> alternatives = new ArrayList<>();
                            flatten(element, alternatives);
                            slots.add(alternatives);
                        }
                    }
                    map.put(type, slots);
                    return null;
                });
        w.getIngredients(collector);

        JsonObject o = new JsonObject();
        o.add("inputs", slots(in));
        o.add("outputs", slots(out));
        JsonObject extra = new JsonObject();
        extra(w, extra, "", 0);
        o.add("extra", extra);
        o.addProperty("class", w.getClass().getName());
        return o;
    }

    private void flatten(Object x, List<Object> to) {
        if (x instanceof Collection) {
            for (Object y : (Collection<?>) x) flatten(y, to);
        } else if (x instanceof Ingredient) {
            Collections.addAll(to, (Object[]) ((Ingredient) x).getMatchingStacks());
        } else if (x instanceof String) {
            to.addAll(OreDictionary.getOres((String) x));
        } else if (x != null) {
            to.add(x);
        }
    }

    private JsonArray slots(Map<Class<?>, List<List<Object>>> map) {
        JsonArray a = new JsonArray();
        for (List<List<Object>> list : map.values())
            for (List<Object> alternatives : list) a.add(slot(alternatives));
        return a;
    }

    /** Один слот: все варианты + имя OreDict, если слот совпадает с ним целиком. */
    private JsonObject slot(List<Object> alternatives) {
        JsonObject o = new JsonObject();
        JsonArray a = new JsonArray();
        Set<String> items = new HashSet<>();
        Set<String> common = null;
        for (Object x : alternatives) {
            if (x instanceof ItemStack) {
                ItemStack s = (ItemStack) x;
                if (s.isEmpty()) continue;
                a.add(stack(s));
                items.add(ct(s));
                Set<String> ores = new HashSet<>();
                for (int id : OreDictionary.getOreIDs(s)) ores.add(OreDictionary.getOreName(id));
                if (common == null) common = ores;
                else common.retainAll(ores);
            } else if (x instanceof FluidStack) {
                a.add(fluid((FluidStack) x));
            } else if (x != null) {
                JsonObject other = new JsonObject();
                other.addProperty("type", x.getClass().getName());
                other.addProperty("value", x.toString());
                a.add(other);
            }
        }
        o.add("any", a);
        if (common != null && items.size() > 1) {
            for (String ore : common) {
                if (OreDictionary.getOres(ore).size() <= items.size()) {
                    o.addProperty("ore", "<ore:" + ore + ">");
                    break;
                }
            }
        }
        return o;
    }

    /** Энергия, время, шансы: вытаскиваем числа из полей обертки и объекта рецепта. */
    private void extra(Object obj, JsonObject to, String prefix, int depth) {
        for (Class<?> c = obj.getClass(); c != null && c != Object.class; c = c.getSuperclass()) {
            for (Field f : c.getDeclaredFields()) {
                if (Modifier.isStatic(f.getModifiers())) continue;
                try {
                    f.setAccessible(true);
                    Object v = f.get(obj);
                    if (v instanceof Number) to.addProperty(prefix + f.getName(), (Number) v);
                    else if (v instanceof Boolean) to.addProperty(prefix + f.getName(), (Boolean) v);
                    else if (v instanceof String) to.addProperty(prefix + f.getName(), (String) v);
                    else if (v != null && depth == 0 && f.getName().toLowerCase().contains("recipe"))
                        extra(v, to, f.getName() + ".", 1);
                } catch (Throwable ignored) {
                }
            }
        }
    }
}
