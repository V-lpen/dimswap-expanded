package me.badpa.dimswap.client;

import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import org.jetbrains.annotations.Nullable;

import java.util.function.Consumer;
import java.util.function.Function;

/** Asks for one line of text. {@code check} returns an error message or null when the text is fine. */
final class PromptScreen extends Screen {
    private final Screen parent;
    private final String initial;
    private final Function<String, String> check;
    private final Consumer<String> done;
    private EditBox box;
    private Button ok;
    @Nullable private String error;

    PromptScreen(Screen parent, Component title, String initial, Function<String, String> check, Consumer<String> done) {
        super(title);
        this.parent = parent;
        this.initial = initial;
        this.check = check;
        this.done = done;
    }

    @Override
    protected void init() {
        int cx = width / 2;
        box = new EditBox(font, cx - 100, height / 2 - 20, 200, 20, title);
        box.setMaxLength(64);
        box.setValue(initial);
        box.setResponder(s -> validate());
        addRenderableWidget(box);
        ok = addRenderableWidget(Button.builder(Component.literal("OK"), b -> submit()).bounds(cx - 102, height / 2 + 14, 100, 20).build());
        addRenderableWidget(Button.builder(Component.literal("Cancel"), b -> onClose()).bounds(cx + 2, height / 2 + 14, 100, 20).build());
        setInitialFocus(box);
        validate();
    }

    private void validate() {
        error = check.apply(box.getValue());
        ok.active = error == null;
    }

    private void submit() {
        if (error != null) return;
        minecraft.gui.setScreen(parent);
        done.accept(box.getValue());
    }

    @Override
    public boolean keyPressed(KeyEvent event) {
        if (event.isConfirmation() && error == null) {
            submit();
            return true;
        }
        return super.keyPressed(event);
    }

    @Override
    public void onClose() {
        minecraft.gui.setScreen(parent);
    }

    @Override
    public void extractRenderState(GuiGraphicsExtractor g, int mouseX, int mouseY, float partialTick) {
        super.extractRenderState(g, mouseX, mouseY, partialTick);
        g.centeredText(font, title, width / 2, height / 2 - 40, 0xFFFFFFFF);
        if (error != null) g.centeredText(font, error, width / 2, height / 2 + 40, 0xFFFF6060);
    }
}
