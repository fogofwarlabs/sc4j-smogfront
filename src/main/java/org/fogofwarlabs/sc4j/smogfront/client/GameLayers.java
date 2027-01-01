package org.fogofwarlabs.sc4j.smogfront.client;

import org.fogofwarlabs.sc4j.base.exception.IgnoreException;
import org.fogofwarlabs.sc4j.engine.ability.EnergySystem;
import org.fogofwarlabs.sc4j.engine.client.display.DetailUtils;
import org.fogofwarlabs.sc4j.engine.client.game.GameScreen;
import org.fogofwarlabs.sc4j.engine.client.game.ScreenSelection;
import org.fogofwarlabs.sc4j.engine.client.hud.HudLayer;
import org.fogofwarlabs.sc4j.engine.client.hud.Minimap;
import org.fogofwarlabs.sc4j.engine.client.render.Canvas;
import org.fogofwarlabs.sc4j.engine.client.render.TextureSampling;
import org.fogofwarlabs.sc4j.engine.client.render.residency.ResidencyPolicies;
import org.fogofwarlabs.sc4j.engine.client.render.residency.ResidencyPool;
import org.fogofwarlabs.sc4j.engine.client.view.GameView;
import org.fogofwarlabs.sc4j.engine.client.world.layer.RallyLayer;
import org.fogofwarlabs.sc4j.engine.client.world.layer.TilesetLayer;
import org.fogofwarlabs.sc4j.engine.client.world.layer.WorldLayer;
import org.fogofwarlabs.sc4j.engine.client.world.layer.WorldView;
import org.fogofwarlabs.sc4j.engine.client.world.particle.ParticleSheet;
import org.fogofwarlabs.sc4j.engine.content.type.UnitType;
import org.fogofwarlabs.sc4j.engine.event.PresentationEventBus;
import org.fogofwarlabs.sc4j.engine.game.Game;
import org.fogofwarlabs.sc4j.engine.resource.ResourceKey;
import org.fogofwarlabs.sc4j.engine.resource.ResourceProvider;
import org.fogofwarlabs.sc4j.engine.rules.StandardOrder;
import org.fogofwarlabs.sc4j.engine.terrain.TerrainLayerKey;
import org.fogofwarlabs.sc4j.smogfront.caligo.CloudSystem;
import org.fogofwarlabs.sc4j.smogfront.client.hud.OrderMarkerLayer;
import org.fogofwarlabs.sc4j.smogfront.client.hud.UnitMarkLayer;
import org.fogofwarlabs.sc4j.smogfront.content.SmogfrontContent;
import org.fogofwarlabs.sc4j.smogfront.map.MapDecals;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

/**
 * The layers of the world of one game, bottom first:
 * <ul>
 *     <li>the ground of the map's tileset with its surface effect ({@link SurfaceGlints}) and the map's decals ({@link DecalLayer}), the marks
 *     the falls of buildings leave on it ({@link EffectLayer#drawGround}) and the rings of the selected units;</li>
 *     <li>the units, the pulses of the area abilities, the projectiles and the effects, the smog and the smoke of the devices;</li>
 *     <li>the fog of war, over all of these, and the labels of the locations of a custom map ({@link MapLabelLayer});</li>
 *     <li>the rally points, the building that waits for its site ({@link SiteSnap}) and the queued sites ({@link SiteQueue});</li>
 *     <li>what the devices show ({@link SmogLayer#drawDevices}), the bars of the work of the units ({@link ModuleUnitLayer#drawWork}), the other
 *     marks of the units and the marks of the person's orders ({@link OrderMarkerLayer}).</li>
 * </ul>
 * The layers are created at once and closed together.
 */
public final class GameLayers implements AutoCloseable {
    private static final @NotNull String GROUND_POOL = "smogfront ground";

    private final @NotNull Game game;

    private final @NotNull TilesetLayer ground;
    private final @Nullable SurfaceGlints glints;
    private final @NotNull DecalLayer decals;
    private final @NotNull GroundMarkLayer groundMarks;
    private final @NotNull FogOfWarLayer fog;
    private final @NotNull MapLabelLayer labels;
    private final @NotNull ModuleUnitLayer units;
    private final @NotNull AbilityPulses pulses;
    private final @NotNull EffectLayer effects;
    private final @NotNull SmogLayer smog;
    private final @NotNull DeviceSmokeLayer smoke;

    private final @NotNull SiteSnap snap;
    private final @NotNull SiteQueue sites;
    private final @NotNull OrderMarkerLayer markers;

    private final @NotNull List<@NotNull AutoCloseable> resources;

    /**
     * Creates a {@link GameLayers} instance: loads the ground, the sheets and the pictures of the layers. If one cannot be read, what was created
     * is closed.
     *
     * @param shared  the shared services of the game's scenes, which give the content, the sprites and the uploads
     * @param canvas  the canvas the layers draw on
     * @param view    the read-only view of the game
     * @param game    the game
     * @param tileset the name of the tileset of the game's map
     * @param events  the presentation events of the game
     * @throws IOException if the tileset, a sheet or a picture cannot be read
     */
    public GameLayers(@NotNull SmogfrontClient shared, @NotNull Canvas canvas, @NotNull GameView view,
                      @NotNull Game game, @NotNull String tileset, @NotNull PresentationEventBus events) throws IOException {
        SmogfrontContent content = shared.getContent();
        ResourceProvider pack = content.getPack();

        this.game = game;

        this.resources = new ArrayList<>();

        try {
            ResidencyPool pool = this.keep(shared.getResidency().createPool(GROUND_POOL, ResidencyPolicies.residentAtOpen()));

            this.ground = this.keep(new TilesetLayer(canvas, view, DetailUtils.loadTileGraphics(pack, ResourceKey.of(tileset)),
                                                     TerrainLayerKey.FINAL_TILE, pool, TextureSampling.LINEAR));
            this.glints = SurfaceGlints.read(canvas, view, pack, tileset);

            if (this.glints != null) {
                this.resources.add(this.glints);
            }

            this.decals = this.keep(new DecalLayer(canvas, pack, game.getMap().find(MapDecals.KEY)));

            pool.awaitResident();

            ParticleSheet puffs = SmokePuffUtils.read(pack);

            this.groundMarks = this.keep(new GroundMarkLayer(canvas, view, pack, events));
            this.fog         = this.keep(new FogOfWarLayer(canvas, view));
            this.labels      = new MapLabelLayer(canvas, view, game, shared.getSkin().getBodyFont(), shared.getTexts());
            this.units       = new ModuleUnitLayer(canvas, view, shared.getSprites(), game);
            this.pulses      = this.keep(new AbilityPulses(canvas, view, game, events, puffs));
            this.effects     = this.keep(new EffectLayer(canvas, view, content, shared.getSprites(), game, events, this.fog, this.units, puffs));
            this.smog        = this.keep(new SmogLayer(canvas, view, game, pack));
            this.smoke       = this.keep(new DeviceSmokeLayer(canvas, view, game, puffs));

            this.units.setAirUnderlay(this.effects::drawUnderAir);

            this.snap    = new SiteSnap(game, view);
            this.sites   = new SiteQueue(game, view, this.units, content.getOrders().getType(StandardOrder.BUILD));
            this.markers = new OrderMarkerLayer(canvas, view, game, content.getOrders(), game.getContent().getTable(UnitType.KIND));
        } catch (IOException | RuntimeException exception) {
            this.close();

            throw exception;
        }
    }

    /**
     * @return the unit layer, which also draws the ghost of a building and tells the units the person remembers
     */
    public @NotNull ModuleUnitLayer getUnits() {
        return this.units;
    }

    /**
     * @return the site snap of the building that waits for its site
     */
    public @NotNull SiteSnap getSnap() {
        return this.snap;
    }

    /**
     * @return the sites the person gave workers
     */
    public @NotNull SiteQueue getSites() {
        return this.sites;
    }

    /**
     * @return the marks of the person's orders
     */
    public @NotNull OrderMarkerLayer getMarkers() {
        return this.markers;
    }


    /**
     * Keeps a layer or a pool to close with the others.
     */
    private <T extends AutoCloseable> @NotNull T keep(@NotNull T resource) {
        this.resources.add(resource);

        return resource;
    }

    /**
     * Creates the world view of the game's screen: these layers with the marks of the units of the screen's selection, the engine's rally layer
     * and the screen's placement layer in their places.
     *
     * @param parts the parts of the screen that is being built
     * @return the created {@link WorldView} instance
     */
    public @NotNull WorldView createWorldView(GameScreen.@NotNull PartContext parts) {
        Canvas canvas = parts.getCanvas();
        GameView view = parts.getView();
        ScreenSelection selection = parts.getScreenSelection();
        UnitMarkLayer marks = new UnitMarkLayer(canvas, view, selection.getSelection(), selection.getDrag(),
                                                this.game.getContent().getTable(UnitType.KIND), this.game.findSystem(EnergySystem.KEY),
                                                this.game.findSystem(CloudSystem.KEY));
        List<WorldLayer> layers = new ArrayList<>();

        layers.add(this.ground);

        if (this.glints != null) {
            layers.add(this.glints);
        }

        layers.add(this.decals);
        layers.add(this.effects::drawGround);
        layers.add(this.groundMarks);
        layers.add(marks::drawRings);
        layers.add(this.units);
        layers.add(this.pulses);
        layers.add(this.effects);
        layers.add(this.smog);
        layers.add(this.groundMarks::drawShells);
        layers.add(this.smoke);
        layers.add(this.fog);
        layers.add(this.labels);
        layers.add(new RallyLayer(canvas, view, selection.getSelection()));
        layers.add(this.snap);
        layers.add(parts.getPlacement());
        layers.add(this.sites);
        layers.add(this.smog::drawDevices);
        layers.add(this.units::drawWork);
        layers.add(marks);
        layers.add(this.markers);

        return new WorldView(layers);
    }

    /**
     * Draws the tint of the known smog on the map area of the minimap, over the HUD.
     *
     * @param hud the HUD of the game screen, laid out on the surface
     */
    public void drawMinimapSmog(@NotNull HudLayer hud) {
        if (hud.findMinimapDisplay() instanceof Minimap minimap && minimap.getWidget().isVisible()) {
            this.smog.drawMinimap(minimap.getMapAreaLeft(), minimap.getMapAreaTop(), minimap.getMapAreaWidth(), minimap.getMapAreaHeight());
        }
    }


    /**
     * Disposes resources: closes the layers in the reverse order of their creation and releases the uploads of the ground.
     */
    @Override
    public void close() {
        for (AutoCloseable resource : this.resources.reversed()) {
            IgnoreException.execute(
                    resource::close
            );
        }

        this.resources.clear();
    }
}
