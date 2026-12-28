package pulse;

import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.client.gui.widget.TextFieldWidget;
import net.minecraft.text.Text;

public class NameScreen extends Screen {
    private final String place;
    private final int px, py, pz;
    private TextFieldWidget field;

    NameScreen(String place, int x, int y, int z) {
        super(Text.literal("Название острова"));
        this.place = place; px = x; py = y; pz = z;
    }
    @Override protected void init() {
        field = new TextFieldWidget(textRenderer, width/2-90, height/2-4, 180, 20, title);
        field.setMaxLength(32);
        addDrawableChild(field);
        setInitialFocus(field);
    }
    @Override public void renderBackground(DrawContext g, int mx, int my, float d) {
        g.fill(0, 0, width, height, 0x50000008);
        Hud.round(g, width/2-100, height/2-30, 200, 68, 8, 0xC00C0C14);
        g.drawCenteredTextWithShadow(textRenderer, "Как назвать остров?", width/2, height/2-20, Config.flow(0, 255));
        g.drawCenteredTextWithShadow(textRenderer, "Enter сохранить, Esc отмена", width/2, height/2+23, 0xFFAAAAC0);
    }
    @Override public boolean keyPressed(int key, int scan, int mods) {
        if (key == 257 || key == 335) {
            if (!field.getText().isBlank()) Rpg.addWay(place, px, py, pz, field.getText());
            close();
            return true;
        }
        return super.keyPressed(key, scan, mods);
    }
    @Override public boolean shouldPause() { return false; }
}
