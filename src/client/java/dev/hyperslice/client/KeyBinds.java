package dev.hyperslice.client;

import net.fabricmc.fabric.api.client.keybinding.v1.KeyBindingHelper;
import net.minecraft.client.option.KeyBinding;
import net.minecraft.client.util.InputUtil;
import org.lwjgl.glfw.GLFW;

/** All controls are ordinary Minecraft key bindings: rebind them under Options > Controls > Hyperslice (4D). */
public final class KeyBinds {
    private static final String CAT = "key.categories.hyperslice";
    public static final KeyBinding ROTATE = reg("rotate_modifier", GLFW.GLFW_KEY_R);
    public static final KeyBinding CYCLE_PLANE = reg("cycle_plane", GLFW.GLFW_KEY_V);
    public static final KeyBinding W_NEG = reg("move_w_neg", GLFW.GLFW_KEY_Z);
    public static final KeyBinding W_POS = reg("move_w_pos", GLFW.GLFW_KEY_X);
    public static final KeyBinding RESET = reg("reset", GLFW.GLFW_KEY_B);
    public static final KeyBinding DEBUG = reg("debug", GLFW.GLFW_KEY_N);
    public static final KeyBinding CONFIG = reg("config", GLFW.GLFW_KEY_O);

    private KeyBinds() {}

    private static KeyBinding reg(String name, int key) {
        return KeyBindingHelper.registerKeyBinding(new KeyBinding("key.hyperslice." + name, InputUtil.Type.KEYSYM, key, CAT));
    }

    public static void init() {}
}
