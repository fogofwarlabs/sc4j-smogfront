package org.fogofwarlabs.sc4j.smogfront.client.campaign;

import org.fogofwarlabs.sc4j.engine.app.ClientScene;
import org.fogofwarlabs.sc4j.engine.app.SceneClient;
import org.fogofwarlabs.sc4j.engine.client.input.InputEvent;
import org.fogofwarlabs.sc4j.engine.client.input.PointerButton;
import org.fogofwarlabs.sc4j.engine.client.render.Canvas;
import org.fogofwarlabs.sc4j.engine.client.render.PictureRenderer;
import org.fogofwarlabs.sc4j.engine.client.render.PictureScaling;
import org.fogofwarlabs.sc4j.engine.client.text.Font;
import org.fogofwarlabs.sc4j.engine.client.ui.Button;
import org.fogofwarlabs.sc4j.engine.client.ui.LayerController;
import org.fogofwarlabs.sc4j.engine.client.ui.UiLayer;
import org.fogofwarlabs.sc4j.engine.content.type.SoundType;
import org.fogofwarlabs.sc4j.engine.resource.ResourceKey;
import org.fogofwarlabs.sc4j.smogfront.campaign.CampaignMission;
import org.fogofwarlabs.sc4j.smogfront.client.SmogfrontClient;
import org.fogofwarlabs.sc4j.smogfront.client.menu.MenuPage;
import org.fogofwarlabs.sc4j.smogfront.client.menu.MenuSkin;
import org.fogofwarlabs.sc4j.smogfront.client.menu.PageScene;
import org.fogofwarlabs.sc4j.smogfront.client.text.GameText;
import org.fogofwarlabs.sc4j.smogfront.client.text.GameTexts;
import org.fogofwarlabs.sc4j.smogfront.client.ui.*;
import org.fogofwarlabs.sc4j.smogfront.computer.ComputerLevel;
import org.fogofwarlabs.sc4j.smogfront.trigger.map.BriefingStep;
import org.fogofwarlabs.sc4j.smogfront.trigger.map.MapText;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.io.IOException;
import java.util.List;

/**
 * Plays the briefing of a mission: the steps of its map one after another, each with the picture and the name of who speaks at the left, its text,
 * which appears letter by letter, and its sound, and at the right the objectives the steps shown so far gave.
 * <p>
 * Next, or a click beside the buttons, shows the rest of the text at once, then the next step; Skip shows the last step with every objective. On
 * the last step Next becomes Start, which starts the mission. Back returns to the mission list.
 */
public final class BriefingScene extends PageScene {
    private static final @NotNull String NAME = "briefing";
    private static final @NotNull String OBJECTIVE_MARK = "-";

    private static final int OBJECTIVES_WIDTH = 340;
    private static final int STEP_WIDTH = MenuPage.INNER_WIDTH - OBJECTIVES_WIDTH - MenuPage.GAP;
    private static final int OBJECTIVES_LEFT = MenuPage.LEFT + STEP_WIDTH + MenuPage.GAP;
    private static final int BODY_HEIGHT = MenuPage.INNER_HEIGHT - 2 * MenuPage.PADDING;
    private static final int PORTRAIT_WIDTH = 344;
    private static final int PORTRAIT_GAP = 26;
    private static final int TEXT_LEFT = PORTRAIT_WIDTH + PORTRAIT_GAP;
    private static final int MARK_WIDTH = 18;
    private static final int LINE_GAP = 6;
    private static final int EDGE = 2;
    private static final int SHADOW = 2;

    private static final float LETTERS_PER_MILLISECOND = 0.05f;

    private final @NotNull MissionLauncher launcher;
    private final @NotNull ClientScene list;

    private final @NotNull CampaignMission mission;
    private final @NotNull ComputerLevel difficulty;
    private final @NotNull List<@NotNull BriefingStep> steps;

    private int step;
    private long stepTime;
    private boolean complete;

    private @Nullable Button proceed;
    private @Nullable Button skip;

    /**
     * Creates a {@link BriefingScene} instance that is not open.
     *
     * @param shared     the shared services of the game's scenes
     * @param launcher   changes to the other scenes of the campaign
     * @param list       the mission list Back returns to
     * @param mission    the mission, whose map has a briefing
     * @param difficulty the difficulty the mission is played at
     */
    public BriefingScene(@NotNull SmogfrontClient shared, @NotNull MissionLauncher launcher, @NotNull ClientScene list,
                         @NotNull CampaignMission mission, @NotNull ComputerLevel difficulty) {
        super(shared);

        this.launcher = launcher;
        this.list     = list;

        this.mission    = mission;
        this.difficulty = difficulty;
        this.steps      = launcher.getData(mission).getBriefing().getSteps();

        this.step     = 0;
        this.stepTime = 0;
        this.complete = false;

        this.proceed = null;
        this.skip    = null;
    }


    /**
     * Creates the layer of the menu with its widgets and their handlers at the scale of the menu ({@link #getScale}, {@link #getTheme}); called
     * each time the scene opens and when the scale or the language changes. The menu keeps what the person chose outside the layer, so that a
     * new layer shows it.
     * <p>
     * The page has the name of the mission as its title, a panel with the shown step, a panel with the objectives, and in the footer Back, the
     * cancel button, Skip, and Next or Start, the default.
     *
     * @return the layer
     */
    @Override
    protected @NotNull UiLayer createLayer() {
        SmogfrontClient shared = this.getShared();
        GameTexts texts = shared.getTexts();
        MenuPage page = new MenuPage(NAME, this.getTheme(), this.mission.getName().get(texts.getLanguage().getTag()));

        page.addPanel("", MenuPage.LEFT, MenuPage.TOP, STEP_WIDTH, MenuPage.INNER_HEIGHT);
        page.addPainted(this::paintStep, MenuPage.LEFT + MenuPage.PADDING, MenuPage.TOP + MenuPage.PADDING, STEP_WIDTH - 2 * MenuPage.PADDING,
                        BODY_HEIGHT);
        page.addPanel(texts.get(GameText.TRIGGER_OBJECTIVES), OBJECTIVES_LEFT, MenuPage.TOP, OBJECTIVES_WIDTH, MenuPage.INNER_HEIGHT);
        page.addPainted(this::paintObjectives, OBJECTIVES_LEFT + MenuPage.PADDING, MenuPage.TOP + PagePanel.STRIP_HEIGHT + MenuPage.PADDING,
                        OBJECTIVES_WIDTH - 2 * MenuPage.PADDING, BODY_HEIGHT - PagePanel.STRIP_HEIGHT);

        Button back = page.addBack(texts.get(GameText.SETUP_BACK));
        Button proceeding = page.addAction("");
        Button skipping = page.addAction(texts.get(GameText.CAMPAIGN_SKIP));
        UiLayer menu = page.build();
        LayerController controller = menu.getController();

        proceeding.setDefault(true);

        controller.bind(back).onActivated(button -> shared.getClient().getScenes().replace(this.list));
        controller.bind(skipping).onActivated(button -> this.skipSteps());
        controller.bind(proceeding).onActivated(button -> {
            if (this.isLastStep()) {
                this.launcher.startMission(this.mission, this.difficulty);
            } else {
                this.advance();
            }
        });

        this.proceed = proceeding;
        this.skip    = skipping;

        this.showButtons();

        return menu;
    }

    private void showButtons() {
        GameTexts texts = this.getShared().getTexts();
        Button proceeding = this.proceed;
        Button skipping = this.skip;

        if (proceeding != null && skipping != null) {
            proceeding.setText(texts.get(this.isLastStep() ? GameText.SETUP_START : GameText.CAMPAIGN_NEXT));
            skipping.setEnabled(!this.isLastStep() || !this.complete);
        }
    }

    private boolean isLastStep() {
        return this.step == this.steps.size() - 1;
    }

    /**
     * Shows the rest of the text at once, or the next step if the text is shown.
     */
    private void advance() {
        if (!this.complete) {
            this.complete = true;
        } else if (!this.isLastStep()) {
            this.showStep(this.step + 1);
        }

        this.showButtons();
    }

    private void skipSteps() {
        this.step     = this.steps.size() - 1;
        this.complete = true;

        this.showButtons();
    }

    private void showStep(int shown) {
        SoundType sound = this.steps.get(shown).getSound();

        this.step     = shown;
        this.stepTime = this.getShared().getMenuSkin().getTime();
        this.complete = false;

        if (sound != null) {
            this.getShared().getSounds().playAlert(sound.getId().getName());
        }
    }

    /**
     * Opens the scene and loads what it shows. A switcher calls it before the next {@link #update} each time it switches to the scene or covers a
     * scene with it, also when the scene is already open.
     * <p>
     * Creates the layer of the menu and starts the first step.
     *
     * @param context the client's shared services
     */
    @Override
    public void open(@NotNull SceneClient context) {
        super.open(context);

        this.showStep(0);
        this.showButtons();
    }

    /**
     * Handles an input event while the scene is current and no layer over it took the event. A covered scene gets only the events the covering
     * scene hands on.
     * <p>
     * A click that no button uses shows the rest of the text or the next step.
     *
     * @param event the event
     * @return {@code true} if the scene used the event, {@code false} otherwise
     */
    @Override
    public boolean handleInput(@NotNull InputEvent event) {
        if (super.handleInput(event)) {
            return true;
        }

        if (event.getType() != InputEvent.Type.BUTTON_PRESSED || event.findButton() != PointerButton.LEFT) {
            return false;
        }

        this.advance();

        return true;
    }

    /**
     * Draws the shown step: the picture of who speaks, their name and the text so far.
     */
    private void paintStep(@NotNull Canvas canvas, float x, float y, float width, float height) throws IOException {
        MenuSkin skin = this.getShared().getMenuSkin();
        InterfaceScale scale = this.getScale();
        BriefingStep shown = this.steps.get(this.step);
        ResourceKey portrait = shown.getPortrait();
        MapText speaker = shown.getSpeaker();
        String language = this.getShared().getTexts().getLanguage().getTag();

        Font body = skin.getBodyFont(scale);
        Font heading = skin.getHeadingFont(scale);
        int accent = skin.getAccent(this.launcher.getPlay().getCampaign().getAct(this.mission).getFaction());

        float textLeft = portrait != null ? x + scale.of(TEXT_LEFT) : x;
        float right = x + width;
        float edge = scale.of(EDGE);
        float lineHeight = body.getLineHeight() + scale.of(LINE_GAP);
        float lineTop = y;

        if (portrait != null) {
            float portraitWidth = scale.of(PORTRAIT_WIDTH);

            canvas.fillRectangle(x, y, portraitWidth, height, PaletteUtils.INK);
            skin.drawPicture(canvas, portrait, x, y, portraitWidth, height, PictureScaling.FILL, PictureRenderer.OPAQUE_WHITE);
            canvas.fillRectangle(x, y + height - edge, portraitWidth, edge, accent);
        }

        if (speaker != null) {
            DrawUtils.drawShadowed(canvas, heading, speaker.get(language), textLeft, lineTop, scale.of(SHADOW), accent);

            lineTop += heading.getLineHeight() + scale.of(LINE_GAP);
            canvas.fillRectangle(textLeft, lineTop, right - textLeft, Math.max(1, scale.round(1)), PaletteUtils.EDGE);
            lineTop += scale.of(2 * LINE_GAP);
        }

        List<String> lines = TextWrapUtils.wrap(body, shown.getText().get(language), right - textLeft);
        int letters = this.countLetters(lines);

        for (String line : lines) {
            DrawUtils.drawShadowed(canvas, body, line.substring(0, Math.min(line.length(), letters)), textLeft, lineTop, 1, PaletteUtils.TEXT);

            letters = Math.max(letters - line.length(), 0);
            lineTop += lineHeight;
        }

        if (this.steps.size() > 1) {
            DrawUtils.drawShadowed(canvas, body, (this.step + 1) + " / " + this.steps.size(), textLeft, y + height - body.getLineHeight(), 1,
                                   PaletteUtils.TEXT_MUTED);
        }
    }

    /**
     * Returns how many letters of the text show, and ends the step once all of them do.
     */
    private int countLetters(@NotNull List<@NotNull String> lines) {
        int count = 0;

        for (String line : lines) {
            count += line.length();
        }

        int shown = (int) ((this.getShared().getMenuSkin().getTime() - this.stepTime) * LETTERS_PER_MILLISECOND);

        if (!this.complete && shown >= count) {
            this.complete = true;

            this.showButtons();
        }

        return this.complete ? count : Math.max(shown, 0);
    }

    /**
     * Draws the objectives that the steps shown so far gave.
     */
    private void paintObjectives(@NotNull Canvas canvas, float x, float y, float width, float height) {
        InterfaceScale scale = this.getScale();
        Font body = this.getShared().getMenuSkin().getBodyFont(scale);
        String language = this.getShared().getTexts().getLanguage().getTag();
        float markWidth = scale.of(MARK_WIDTH);
        float lineHeight = body.getLineHeight() + scale.of(LINE_GAP);
        float lineTop = y;

        for (BriefingStep shown : this.steps.subList(0, this.step + 1)) {
            for (MapText objective : shown.getObjectives()) {
                DrawUtils.drawShadowed(canvas, body, OBJECTIVE_MARK, x, lineTop, 1, PaletteUtils.AMBER);

                for (String line : TextWrapUtils.wrap(body, objective.get(language), width - markWidth)) {
                    DrawUtils.drawShadowed(canvas, body, line, x + markWidth, lineTop, 1, PaletteUtils.TEXT);

                    lineTop += lineHeight;
                }

                lineTop += scale.of(LINE_GAP);
            }
        }
    }
}
