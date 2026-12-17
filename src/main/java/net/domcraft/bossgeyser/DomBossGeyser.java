package net.domcraft.bossgeyser;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.regex.Pattern;
import org.geysermc.event.subscribe.Subscribe;
import org.geysermc.geyser.api.entity.custom.CustomEntityDefinition;
import org.geysermc.geyser.api.entity.definition.GeyserEntityDefinition;
import org.geysermc.geyser.api.entity.property.GeyserEntityProperty;
import org.geysermc.geyser.api.entity.property.type.GeyserIntEntityProperty;
import org.geysermc.geyser.api.entity.type.GeyserEntity;
import org.geysermc.geyser.api.event.java.ServerSpawnEntityEvent;
import org.geysermc.geyser.api.event.lifecycle.GeyserDefineEntitiesEvent;
import org.geysermc.geyser.api.event.lifecycle.GeyserDefineEntityPropertiesEvent;
import org.geysermc.geyser.api.event.lifecycle.GeyserPreInitializeEvent;
import org.geysermc.geyser.api.extension.Extension;
import org.geysermc.geyser.api.util.Identifier;

/**
 * Shows the domboss boss models to Bedrock players as custom entities. Uses only Geyser's public API:
 * <ul>
 *   <li>at start, registers {@code studiodom:boss_<model>} for every model in {@code models.txt} (written by the boss
 *       server's BedrockPackBuilder next to the Bedrock pack) with an int property {@code studiodom:anim}</li>
 *   <li>a spawn whose UUID starts with "SDBM" (5344424d) is a model boss's core: its Bedrock definition becomes the
 *       model's custom entity (the hash in the UUID picks the model)</li>
 *   <li>a {@code minecraft:marker} spawn whose UUID starts with "SDBA" (53444241) is a signal: it is cancelled (never
 *       shown) and the core it names gets the animation value in {@code studiodom:anim}</li>
 * </ul>
 * The Bedrock pack's animation controller turns the value into an animation on the client. Format 1; see README.
 */
public final class DomBossGeyser implements Extension {
    static final int MODEL_MAGIC = 0x5344424d;
    static final int ANIM_MAGIC = 0x53444241;
    static final String NS = "studiodom";
    static final Identifier PROPERTY = Identifier.of(NS, "anim");
    private static final Pattern NAME = Pattern.compile("[a-z0-9_]{1,64}");

    /** One model from models.txt. */
    record Model(String name, List<String> animations, Identifier id) {
        int maxValue() {
            return 3 * animations.size();
        }
    }

    private final Map<Integer, Model> byHash = new LinkedHashMap<>();
    private final Map<Identifier, Model> byId = new LinkedHashMap<>();
    private final Map<Identifier, GeyserEntityDefinition> definitions = new ConcurrentHashMap<>();
    private final Map<Identifier, GeyserIntEntityProperty> properties = new ConcurrentHashMap<>();
    private final Set<String> warned = ConcurrentHashMap.newKeySet();

    @Subscribe
    public void onPreInitialize(GeyserPreInitializeEvent event) {
        Path file = dataFolder().resolve("models.txt");
        try {
            if (!Files.exists(file)) {
                Files.createDirectories(dataFolder());
                Files.writeString(file, "# domboss-geyser models: copy models.txt from BedrockPackBuilder here. <model> <anim1,anim2,...>\n",
                        StandardCharsets.UTF_8);
            }
            for (Model m : parse(Files.readAllLines(file, StandardCharsets.UTF_8))) {
                Model clash = byHash.put(hash(m.name()), m);
                if (clash != null) logger().warning("models.txt: " + m.name() + " and " + clash.name() + " share a hash; " + clash.name() + " is dropped");
                byId.put(m.id(), m);
            }
            logger().info("models: " + byId.size() + " " + byId.values().stream().map(m -> m.name() + "(" + m.animations().size() + ")").toList());
        } catch (IOException | IllegalArgumentException e) {
            logger().error("models.txt could not be read; no boss models this run: " + e);
            byHash.clear();
            byId.clear();
        }
    }

    @Subscribe
    public void onDefineEntities(GeyserDefineEntitiesEvent event) {
        for (Model m : byId.values()) {
            GeyserEntityDefinition existing = null;
            for (GeyserEntityDefinition d : event.entities()) if (d.identifier().equals(m.id())) existing = d;
            if (existing != null && existing.vanilla()) {
                logger().error(m.id() + " is a vanilla identifier; model " + m.name() + " skipped");
                continue;
            }
            if (existing == null) {
                existing = CustomEntityDefinition.of(m.id());
                event.register((CustomEntityDefinition) existing);
            }
            definitions.put(m.id(), existing);
        }
        logger().info("registered " + definitions.size() + " boss entities");
    }

    @Subscribe
    public void onDefineProperties(GeyserDefineEntityPropertiesEvent event) {
        for (Model m : byId.values()) {
            if (!definitions.containsKey(m.id())) continue;
            GeyserIntEntityProperty prop = null;
            for (GeyserEntityProperty<?> p : event.properties(m.id())) {
                if (p.identifier().equals(PROPERTY) && p instanceof GeyserIntEntityProperty ip) prop = ip;
            }
            if (prop == null) prop = event.registerIntegerProperty(m.id(), PROPERTY, 0, Math.max(1, m.maxValue()), 0);
            properties.put(m.id(), prop);
        }
    }

    @Subscribe
    public void onSpawn(ServerSpawnEntityEvent event) {
        UUID uuid = event.uuid();
        int magic = (int) (uuid.getMostSignificantBits() >>> 32);
        if (magic == ANIM_MAGIC) {
            event.setCancelled(true); // a signal, never an entity on the client
            signal(event, (int) uuid.getMostSignificantBits(), (int) (uuid.getLeastSignificantBits() >>> 32));
        } else if (magic == MODEL_MAGIC) {
            Model m = byHash.get((int) uuid.getMostSignificantBits());
            GeyserEntityDefinition def = m == null ? null : definitions.get(m.id());
            if (def == null) {
                if (warned.add("model:" + (int) uuid.getMostSignificantBits())) {
                    logger().warning("a boss with an unknown model (hash " + Integer.toHexString((int) uuid.getMostSignificantBits())
                            + ") is shown as its vanilla entity; is models.txt up to date?");
                }
                return;
            }
            event.definition(def);
            logger().debug("boss " + event.entityId() + " (" + event.entityType().identifier() + ") shown as " + m.id() + " to "
                    + event.connection().bedrockUsername());
        }
    }

    private void signal(ServerSpawnEntityEvent event, int coreId, int value) {
        GeyserEntity core = event.connection().entities().byJavaId(coreId);
        if (core == null) {
            logger().debug("anim " + value + " for entity " + coreId + " which " + event.connection().bedrockUsername() + " does not see");
            return;
        }
        Identifier id = core.definition().identifier();
        Model m = byId.get(id);
        GeyserIntEntityProperty prop = properties.get(id);
        if (m == null || prop == null) return;
        if (value < 0 || value > m.maxValue()) {
            if (warned.add("value:" + m.name() + ":" + value)) {
                logger().warning("anim value " + value + " is out of range for " + m.name() + " (0.." + m.maxValue()
                        + "); the server's model has more animations than models.txt");
            }
            return;
        }
        core.updateProperty(prop, value);
        logger().debug("boss " + coreId + " " + m.name() + " anim " + value + " for " + event.connection().bedrockUsername());
    }

    static List<Model> parse(List<String> lines) {
        List<Model> out = new ArrayList<>();
        for (String raw : lines) {
            String line = raw.trim();
            if (line.isEmpty() || line.startsWith("#")) continue;
            String[] p = line.split("\\s+", 2);
            if (!NAME.matcher(p[0]).matches()) throw new IllegalArgumentException("bad model name: " + p[0]);
            List<String> anims = p.length < 2 || p[1].isBlank() ? List.of() : List.of(p[1].trim().split(","));
            out.add(new Model(p[0], anims, Identifier.of(NS, "boss_" + p[0])));
        }
        return out;
    }

    /** FNV-1a 32-bit of the UTF-8 name (the same as the boss server's BedrockCodes.hash). */
    static int hash(String model) {
        int h = 0x811c9dc5;
        for (byte b : model.getBytes(StandardCharsets.UTF_8)) {
            h ^= b & 0xff;
            h *= 0x01000193;
        }
        return h;
    }
}
