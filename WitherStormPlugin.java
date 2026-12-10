package dev.witherstorm;

import io.papermc.paper.entity.TeleportFlag;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextDecoration;
import net.kyori.adventure.title.Title;
import org.bukkit.*;
import org.bukkit.attribute.Attribute;
import org.bukkit.attribute.AttributeInstance;
import org.bukkit.block.Block;
import org.bukkit.block.BlockFace;
import org.bukkit.block.data.BlockData;
import org.bukkit.command.Command;
import org.bukkit.command.CommandExecutor;
import org.bukkit.command.CommandSender;
import org.bukkit.configuration.file.FileConfiguration;
import org.bukkit.entity.*;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.BlockPlaceEvent;
import org.bukkit.event.entity.EntityDamageEvent;
import org.bukkit.event.entity.EntityDamageEvent.DamageCause;
import org.bukkit.event.entity.EntityTargetEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.world.ChunkLoadEvent;
import org.bukkit.inventory.ItemStack;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.potion.PotionEffect;
import org.bukkit.potion.PotionEffectType;
import org.bukkit.scheduler.BukkitRunnable;
import org.bukkit.util.Transformation;
import org.bukkit.util.Vector;
import org.joml.Quaternionf;
import org.joml.Vector3f;

import java.time.Duration;
import java.util.*;

/* =====================================================================
 *  WITHER STORM  -  main plugin class
 * ===================================================================== */
public final class WitherStormPlugin extends JavaPlugin implements Listener, CommandExecutor {

    static WitherStormPlugin I;
    NamespacedKey keepKey;
    NamespacedKey stormKey;
    final Map<UUID, Storm> storms = new HashMap<>();
    Apocalypse apoc;

    @Override
    public void onEnable() {
        I = this;
        saveDefaultConfig();
        keepKey = new NamespacedKey(this, "keep");
        stormKey = new NamespacedKey(this, "storm");
        getServer().getPluginManager().registerEvents(this, this);
        if (getCommand("witherstorm") != null) getCommand("witherstorm").setExecutor(this);
        getLogger().info("WitherStorm enabled. Build the wither ritual with a COMMAND BLOCK as the middle head.");
    }

    @Override
    public void onDisable() {
        for (Storm s : new ArrayList<>(storms.values())) s.cleanup();
        storms.clear();
        if (apoc != null) apoc.abort();
    }

    /* ------------------------------------------------------------ helpers */

    static Title mk(String main, NamedTextColor col, String sub, int inT, int stayT, int outT) {
        return Title.title(
                Component.text(main, col, TextDecoration.BOLD),
                Component.text(sub, NamedTextColor.GRAY),
                Title.Times.times(Duration.ofMillis(inT * 50L), Duration.ofMillis(stayT * 50L), Duration.ofMillis(outT * 50L)));
    }

    static boolean breakBlock(World w, int x, int y, int z, boolean bedrock) {
        if (y < w.getMinHeight() || y >= w.getMaxHeight() || !w.isChunkLoaded(x >> 4, z >> 4)) return false;
        Block b = w.getBlockAt(x, y, z);
        Material m = b.getType();
        if (m.isAir()) return false;
        if (m == Material.BEDROCK) {
            if (!bedrock) return false;
        } else if (m.getHardness() < 0) {
            return false;
        }
        b.setType(Material.AIR, false);
        return true;
    }

    Storm spawnStorm(Location loc) {
        World world = loc.getWorld();
        Wither w = world.spawn(loc, Wither.class, x -> {
            x.setPersistent(false);
            x.getPersistentDataContainer().set(stormKey, PersistentDataType.BYTE, (byte) 1);
        });
        Storm s = new Storm(this, w);
        storms.put(w.getUniqueId(), s);
        s.runTaskTimer(this, 1L, 1L);
        return s;
    }

    /* ------------------------------------------------------------ ritual */

    static boolean isSoul(Material m) { return m == Material.SOUL_SAND || m == Material.SOUL_SOIL; }
    static boolean isSkull(Material m) { return m == Material.WITHER_SKELETON_SKULL || m == Material.WITHER_SKELETON_WALL_SKULL; }
    static boolean isCmd(Material m) {
        return m == Material.COMMAND_BLOCK || m == Material.CHAIN_COMMAND_BLOCK || m == Material.REPEATING_COMMAND_BLOCK;
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onPlace(BlockPlaceEvent e) {
        Block b = e.getBlockPlaced();
        Material m = b.getType();
        if (isCmd(m)) {
            tryRitual(b, e.getPlayer());
        } else if (isSkull(m)) {
            for (BlockFace f : new BlockFace[]{BlockFace.NORTH, BlockFace.SOUTH, BlockFace.EAST, BlockFace.WEST}) {
                Block n = b.getRelative(f);
                if (isCmd(n.getType()) && tryRitual(n, e.getPlayer())) break;
            }
        }
    }

    boolean tryRitual(Block c, Player player) {
        int[][] axes = {{1, 0}, {0, 1}};
        for (int[] ax : axes) {
            int dx = ax[0], dz = ax[1];
            Block b1 = c.getRelative(0, -1, 0);
            Block b2 = c.getRelative(0, -2, 0);
            if (!isSoul(b1.getType()) || !isSoul(b2.getType())) continue;
            Block a1 = b1.getRelative(dx, 0, dz), a2 = b1.getRelative(-dx, 0, -dz);
            Block h1 = c.getRelative(dx, 0, dz), h2 = c.getRelative(-dx, 0, -dz);
            if (!isSoul(a1.getType()) || !isSoul(a2.getType())) continue;
            if (!isSkull(h1.getType()) || !isSkull(h2.getType())) continue;
            if (!player.hasPermission("witherstorm.summon")) {
                player.sendMessage(Component.text("You are not allowed to summon the Wither Storm.", NamedTextColor.RED));
                return false;
            }
            Location spawn = b2.getLocation().add(0.5, 0, 0.5);
            for (Block x : new Block[]{c, h1, h2, b1, b2, a1, a2}) x.setType(Material.AIR, false);
            spawn.getWorld().strikeLightningEffect(spawn);
            spawnStorm(spawn);
            Bukkit.broadcast(Component.text("The command block awakens... the WITHER STORM has been summoned!", NamedTextColor.DARK_PURPLE));
            return true;
        }
        return false;
    }

    /* ------------------------------------------------------------ events */

    @EventHandler(priority = EventPriority.HIGHEST)
    public void onDamage(EntityDamageEvent e) {
        if (!(e.getEntity() instanceof Wither w)) return;
        Storm s = storms.get(w.getUniqueId());
        if (s == null) return;
        DamageCause c = e.getCause();
        boolean fromPlayerSide = c == DamageCause.ENTITY_ATTACK || c == DamageCause.ENTITY_SWEEP_ATTACK
                || c == DamageCause.PROJECTILE || c == DamageCause.MAGIC || c == DamageCause.THORNS;
        if (!fromPlayerSide || s.phase >= 15) {
            e.setCancelled(true);
            return;
        }
        double floor = s.deathFloor();
        if (w.getHealth() - e.getFinalDamage() <= floor) {
            e.setCancelled(true);
            w.setHealth(Math.max(1.0, floor));
        }
    }

    @EventHandler
    public void onTarget(EntityTargetEvent e) {
        if (e.getEntity() instanceof Wither w && storms.containsKey(w.getUniqueId()) && !(e.getTarget() instanceof Player)) {
            e.setCancelled(true);
        }
    }

    @EventHandler
    public void onChunkLoad(ChunkLoadEvent e) {
        if (apoc != null && apoc.wipeStarted) {
            apoc.queue.add(new ChunkJob(e.getWorld(), e.getChunk().getX(), e.getChunk().getZ()));
        }
    }

    @EventHandler
    public void onJoin(PlayerJoinEvent e) {
        if (apoc != null) apoc.prepare(e.getPlayer());
    }

    /* ------------------------------------------------------------ commands */

    @Override
    public boolean onCommand(CommandSender s, Command cmd, String label, String[] a) {
        if (!s.hasPermission("witherstorm.admin")) {
            s.sendMessage(Component.text("No permission.", NamedTextColor.RED));
            return true;
        }
        String sub = a.length > 0 ? a[0].toLowerCase() : "help";
        switch (sub) {
            case "summon" -> {
                if (!(s instanceof Player p)) { s.sendMessage("Players only."); return true; }
                spawnStorm(p.getLocation().add(0, 3, 0));
            }
            case "phase" -> {
                if (a.length < 2) { s.sendMessage("Usage: /witherstorm phase <1-15>"); return true; }
                try {
                    int n = Math.max(1, Math.min(15, Integer.parseInt(a[1])));
                    for (Storm st : new ArrayList<>(storms.values())) st.forced = n;
                    s.sendMessage("Forced phase " + n + " on all storms.");
                } catch (NumberFormatException ex) { s.sendMessage("Not a number."); }
            }
            case "kill" -> {
                for (Storm st : new ArrayList<>(storms.values())) st.cleanup();
                storms.clear();
                if (apoc != null) apoc.abort();
                s.sendMessage("All storms removed.");
            }
            case "reload" -> { reloadConfig(); s.sendMessage("Config reloaded."); }
            default -> s.sendMessage("/witherstorm <summon|phase <1-15>|kill|reload>");
        }
        return true;
    }
}

/* =====================================================================
 *  STORM  -  the 15 phase Wither
 * ===================================================================== */
final class Storm extends BukkitRunnable {

    static final String[] NAMES = {
            "Awakening", "Hunger", "Spreading Shadow", "Tentacles", "Rage", "Devouring", "Eclipse", "Skyfall",
            "Abyss", "Cataclysm", "Oblivion", "Armageddon", "Ragnarok", "Extinction", "THE END"};

    final WitherStormPlugin pl;
    final Wither w;
    final World world;
    final Random rnd = new Random();
    final List<ItemDisplay> heads = new ArrayList<>();
    final List<double[]> offs = new ArrayList<>();
    int tick = 0, phase = 0, forced = 0;
    double scale = 1, maxHp;
    Location lastLoc;

    Storm(WitherStormPlugin pl, Wither w) {
        this.pl = pl;
        this.w = w;
        this.world = w.getWorld();
        this.maxHp = Math.min(2000.0, pl.getConfig().getDouble("storm.max-health", 1000.0));
        setAttr(Attribute.MAX_HEALTH, maxHp);
        w.setHealth(maxHp);
        w.setCustomNameVisible(true);
        lastLoc = w.getLocation();
        enter(1);
    }

    void setAttr(Attribute a, double v) {
        AttributeInstance i = w.getAttribute(a);
        if (i != null) i.setBaseValue(v);
    }

    double deathFloor() { return maxHp / 15.0 - 2.0; }

    int computePhase() {
        double hp = w.getHealth();
        int byHp = 1 + (int) Math.floor((maxHp - hp) / maxHp * 15.0 + 1e-6);
        int secs = Math.max(5, pl.getConfig().getInt("storm.auto-escalate-seconds", 90));
        int byTime = 1 + tick / (secs * 20);
        return Math.min(15, Math.max(forced, Math.max(byHp, byTime)));
    }

    void enter(int p) {
        phase = p;
        scale = 1 + (p - 1) * 15.0 / 14.0; // 1 -> 16
        setAttr(Attribute.SCALE, scale);
        setAttr(Attribute.ARMOR, p);
        w.customName(Component.text("\u2620 WITHER STORM \u2620 ", NamedTextColor.DARK_PURPLE)
                .append(Component.text("Phase " + p + "/15", NamedTextColor.RED)));
        syncHeads();

        Title t = WitherStormPlugin.mk("PHASE " + p, p >= 11 ? NamedTextColor.DARK_RED : NamedTextColor.LIGHT_PURPLE,
                NAMES[p - 1], 5, 40, 10);
        for (Player pl2 : world.getPlayers()) pl2.showTitle(t);
        Location loc = w.getLocation().add(0, scale * 1.5, 0);
        world.playSound(loc, Sound.ENTITY_WITHER_SPAWN, SoundCategory.HOSTILE, 8f, Math.max(0.5f, 1.2f - p * 0.05f));
        world.spawnParticle(Particle.EXPLOSION_EMITTER, loc, 3 + p, scale, scale, scale, 0);
        if (p >= 6) world.setStorm(true);
        if (p >= 10) world.setThundering(true);

        if (p == 15 && pl.apoc == null) {
            Apocalypse ap = new Apocalypse(pl, this);
            if (ap.begin()) {
                pl.apoc = ap;
                w.setInvulnerable(true);
            }
        }
    }

    void syncHeads() {
        int want = 3 + (phase - 1) * 2; // 3 .. 31 extra heads
        while (heads.size() < want) {
            int i = heads.size();
            double ang = i * 2.399963, rad = 0.35 + rnd.nextDouble() * 1.1, h = 1.2 + rnd.nextDouble() * 2.4;
            ItemDisplay d = world.spawn(w.getLocation(), ItemDisplay.class, x -> {
                x.setItemStack(new ItemStack(Material.WITHER_SKELETON_SKULL));
                x.setPersistent(false);
                x.setTeleportDuration(2);
                x.setViewRange(8f);
                x.setBrightness(new Display.Brightness(12, 12));
            });
            heads.add(d);
            offs.add(new double[]{ang, rad, h});
        }
        float f = (float) Math.max(1.0, scale * 0.9);
        for (ItemDisplay d : heads) {
            d.setTransformation(new Transformation(new Vector3f(), new Quaternionf(), new Vector3f(f, f, f), new Quaternionf()));
        }
    }

    void updateHeads() {
        Location base = w.getLocation();
        double spin = tick * 0.04;
        for (int i = 0; i < heads.size(); i++) {
            ItemDisplay d = heads.get(i);
            if (!d.isValid()) continue;
            double[] o = offs.get(i);
            double a = o[0] + spin * (i % 2 == 0 ? 1 : -1);
            Location l = base.clone().add(Math.cos(a) * o[1] * scale, o[2] * scale, Math.sin(a) * o[1] * scale);
            l.setYaw(base.getYaw());
            d.teleport(l);
        }
    }

    void removeHeads() {
        for (ItemDisplay d : heads) if (d.isValid()) d.remove();
        heads.clear();
        offs.clear();
    }

    void destroyBody() {
        lastLoc = w.getLocation();
        removeHeads();
        w.remove();
        pl.storms.remove(w.getUniqueId());
        try { cancel(); } catch (IllegalStateException ignored) { }
    }

    void cleanup() {
        removeHeads();
        if (w.isValid()) w.remove();
        try { cancel(); } catch (IllegalStateException ignored) { }
    }

    @Override
    public void run() {
        if (!w.isValid()) {
            removeHeads();
            pl.storms.remove(w.getUniqueId());
            cancel();
            return;
        }
        tick++;
        lastLoc = w.getLocation();
        int np = computePhase();
        while (phase < np) enter(phase + 1);
        updateHeads();
        combat();
    }

    /* ------------------------------------------------------------ combat */

    Player nearest(Location l, List<Player> ps) {
        Player best = null;
        double bd = Double.MAX_VALUE;
        for (Player p : ps) {
            double d = p.getLocation().distanceSquared(l);
            if (d < bd) { bd = d; best = p; }
        }
        return best;
    }

    void combat() {
        FileConfiguration cfg = pl.getConfig();
        Location c = w.getLocation().add(0, scale * 1.75, 0);
        List<Player> ps = new ArrayList<>();
        for (Player p : world.getPlayers()) {
            if (p.isDead() || p.getGameMode() == GameMode.SPECTATOR) continue;
            if (p.getLocation().distanceSquared(c) <= 150 * 150) ps.add(p);
        }
        if (ps.isEmpty()) return;

        // hunt the nearest player
        if (tick % 20 == 0) {
            Player n = nearest(c, ps);
            if (n != null) w.setTarget(n);
        }

        // extra heads shoot skulls
        if (tick % 5 == 0) {
            for (ItemDisplay d : heads) {
                if (rnd.nextDouble() < 0.005 + phase * 0.002) {
                    Player t = nearest(d.getLocation(), ps);
                    if (t != null) shootSkull(d.getLocation(), t);
                }
            }
        }

        // body slam on anyone close
        if (phase >= 2 && tick % 20 == 0) {
            double reach = 4 + scale * 1.5;
            for (Player p : ps) {
                if (p.getLocation().distanceSquared(c) <= reach * reach) {
                    p.damage(phase * 1.2, w);
                    Vector away = p.getLocation().toVector().subtract(c.toVector());
                    if (away.lengthSquared() < 0.01) away = new Vector(0, 1, 0);
                    p.setVelocity(away.normalize().multiply(1.5).setY(0.8));
                }
            }
        }

        // lightning
        if (phase >= 3 && tick % 80 == 0) {
            int n = 1 + phase / 5;
            for (int i = 0; i < n; i++) {
                Player p = ps.get(rnd.nextInt(ps.size()));
                world.strikeLightning(p.getLocation().add(rnd.nextInt(13) - 6, 0, rnd.nextInt(13) - 6));
            }
        }

        // tractor beam
        if (phase >= 5) {
            for (Player p : ps) {
                Vector v = c.toVector().subtract(p.getLocation().toVector());
                double d = v.length();
                if (d > 8 && d < 90) p.setVelocity(p.getVelocity().add(v.normalize().multiply(0.012 * (phase - 4))));
            }
        }

        // TNT rain
        if (phase >= 7 && tick % 60 == 0) {
            int n = 1 + phase / 4;
            for (Player p : ps) {
                for (int i = 0; i < n; i++) {
                    Location l = p.getLocation().add(rnd.nextInt(17) - 8, 25, rnd.nextInt(17) - 8);
                    final float y = Math.min(10f, 4f + phase * 0.4f);
                    world.spawn(l, TNTPrimed.class, t -> { t.setFuseTicks(60); t.setYield(y); });
                }
            }
        }

        // fireballs
        if (phase >= 9 && tick % 50 == 0) {
            int n = 1 + (phase - 9) / 2;
            for (Player p : ps) {
                for (int i = 0; i < n; i++) {
                    Location from = c.clone().add(rnd.nextInt(9) - 4, scale, rnd.nextInt(9) - 4);
                    Vector dir = p.getEyeLocation().toVector().subtract(from.toVector()).normalize();
                    final float y = 2f + phase * 0.3f;
                    world.spawn(from, LargeFireball.class, f -> {
                        f.setShooter(w);
                        f.setDirection(dir);
                        f.setYield(y);
                    });
                }
            }
        }

        // minions
        if (phase >= 11 && tick % 200 == 0) {
            int count = 0;
            for (Entity e : world.getNearbyEntities(c, 80, 80, 80)) if (e instanceof WitherSkeleton) count++;
            if (count < 14) {
                for (int i = 0; i < 2; i++) {
                    Player p = ps.get(rnd.nextInt(ps.size()));
                    int x = p.getLocation().getBlockX() + rnd.nextInt(17) - 8;
                    int z = p.getLocation().getBlockZ() + rnd.nextInt(17) - 8;
                    int y = world.getHighestBlockYAt(x, z) + 1;
                    world.spawn(new Location(world, x + 0.5, y, z + 0.5), WitherSkeleton.class);
                }
            }
        }

        // wither effect
        if (phase >= 13 && tick % 100 == 0) {
            for (Player p : ps) p.addPotionEffect(new PotionEffect(PotionEffectType.WITHER, 100, Math.min(3, phase / 5)));
        }

        // destruction
        if (cfg.getBoolean("storm.destroy-blocks", true) && tick % 2 == 0) destroyAround(c);
    }

    void shootSkull(Location from, Player t) {
        Vector dir = t.getEyeLocation().toVector().subtract(from.toVector()).normalize();
        final float yield = Math.min(8f, 1f + phase * 0.5f);
        world.spawn(from.clone().add(dir.clone().multiply(1.5)), WitherSkull.class, s -> {
            s.setShooter(w);
            s.setDirection(dir);
            s.setVelocity(dir.clone().multiply(1.2));
            s.setCharged(phase >= 4);
            s.setYield(yield);
            s.setIsIncendiary(phase >= 8);
        });
    }

    void destroyAround(Location c) {
        double R = 3 + phase * 2.6;
        int samples = 15 + phase * 30;
        for (int i = 0; i < samples; i++) {
            double x = (rnd.nextDouble() * 2 - 1) * R, y = (rnd.nextDouble() * 2 - 1) * R, z = (rnd.nextDouble() * 2 - 1) * R;
            if (x * x + y * y + z * z > R * R) continue;
            WitherStormPlugin.breakBlock(world, c.getBlockX() + (int) x, c.getBlockY() + (int) y, c.getBlockZ() + (int) z, false);
        }
    }
}

/* =====================================================================
 *  APOCALYPSE  -  night, moon, world wipe, remains, galaxy black hole, GG
 * ===================================================================== */
final class Apocalypse extends BukkitRunnable {

    enum S { MOON, WIPE, WAIT, HOLE }

    final WitherStormPlugin pl;
    final Storm storm;
    final World world;
    final Random rnd = new Random();
    final Map<UUID, Boolean> oldFly = new HashMap<>();
    final Map<UUID, Integer> consumed = new HashMap<>();
    final ArrayDeque<ChunkJob> queue = new ArrayDeque<>();

    S s = S.MOON;
    int t = 0, moonTicks, waitLeft, holeT = 0, endT = -1;
    double radius = 3;
    boolean wipeStarted = false;
    Player target;
    SphereDisplay moon, hole;
    Location moonStart, holeCenter, remains;

    Apocalypse(WitherStormPlugin pl, Storm storm) {
        this.pl = pl;
        this.storm = storm;
        this.world = storm.world;
    }

    FileConfiguration cfg() { return pl.getConfig(); }

    Player pickTarget() {
        Player p = Bukkit.getPlayerExact(cfg().getString("apocalypse.target-player", "Uij100"));
        if (p != null && p.isOnline() && p.getWorld().equals(world)) return p;
        if (cfg().getBoolean("apocalypse.fallback-to-random-player", true)) {
            List<Player> l = world.getPlayers();
            if (!l.isEmpty()) return l.get(rnd.nextInt(l.size()));
        }
        return null;
    }

    void prepare(Player p) {
        oldFly.putIfAbsent(p.getUniqueId(), p.getAllowFlight());
        p.setAllowFlight(true);
        p.setInvulnerable(true);
        p.setPlayerTime(18000, false);
        if (wipeStarted) p.setFlying(true);
    }

    void restore(Player p) {
        Boolean f = oldFly.get(p.getUniqueId());
        if (f != null) p.setAllowFlight(f);
        p.setInvulnerable(false);
        p.removePotionEffect(PotionEffectType.BLINDNESS);
        p.removePotionEffect(PotionEffectType.DARKNESS);
        p.resetPlayerTime();
        p.clearTitle();
    }

    boolean begin() {
        target = pickTarget();
        if (target == null) return false;
        moonTicks = Math.max(100, cfg().getInt("apocalypse.moon-fall-seconds", 25) * 20);
        for (Player p : Bukkit.getOnlinePlayers()) prepare(p);
        world.setTime(18000);
        world.setStorm(true);
        world.setThundering(true);

        Bukkit.broadcast(Component.text("The sky turns to night... something is falling from the heavens.", NamedTextColor.DARK_RED));
        Title tt = WitherStormPlugin.mk("THE MOON FALLS", NamedTextColor.DARK_RED, "It is coming for " + target.getName(), 10, 80, 20);
        for (Player p : Bukkit.getOnlinePlayers()) {
            p.showTitle(tt);
            p.playSound(p.getLocation(), Sound.ENTITY_ENDER_DRAGON_GROWL, 3f, 0.5f);
        }

        Vector dir = new Vector(0.6, 0, 0.8).normalize();
        moonStart = target.getLocation().clone().add(dir.multiply(110)).add(0, 140, 0);
        moon = SphereDisplay.build(pl, world, moonStart, 8, 3.0,
                new Material[]{Material.WHITE_CONCRETE, Material.WHITE_CONCRETE, Material.WHITE_CONCRETE,
                        Material.LIGHT_GRAY_CONCRETE, Material.LIGHT_GRAY_CONCRETE, Material.GRAY_CONCRETE}, true);
        runTaskTimer(pl, 1L, 1L);
        return true;
    }

    @Override
    public void run() {
        t++;
        switch (s) {
            case MOON -> moonTick();
            case WIPE -> wipeTick();
            case WAIT -> {
                wipeTick();
                if (--waitLeft <= 0) startHole();
            }
            case HOLE -> {
                wipeTick();
                holeTick();
            }
        }
    }

    /* ------------------------------------------------------------ moon */

    void moonTick() {
        if (target == null || !target.isOnline()) {
            target = pickTarget();
            if (target == null) { abort(); return; }
        }
        for (Player p : Bukkit.getOnlinePlayers()) p.setPlayerTime(18000, false);
        Location tl = target.getLocation();
        double p = Math.min(1.0, (double) t / moonTicks);
        double e = Math.pow(p, 1.6);
        Location pos = moonStart.clone().add(tl.toVector().subtract(moonStart.toVector()).multiply(e));
        moon.teleport(pos);
        world.spawnParticle(Particle.FLAME, pos, 40, 24, 24, 24, 0.05, null, true);
        if (t % 10 == 0) {
            for (Player pl2 : Bukkit.getOnlinePlayers()) pl2.playSound(pl2.getLocation(), Sound.ENTITY_LIGHTNING_BOLT_THUNDER, 2f, 0.5f);
        }
        if (pos.distanceSquared(tl) <= 22 * 22 || p >= 1.0) impact(pos);
    }

    void impact(Location pos) {
        moon.remove();
        moon = null;
        storm.destroyBody();
        remains = storm.lastLoc.clone();

        world.spawnParticle(Particle.EXPLOSION_EMITTER, pos, 60, 20, 20, 20, 0, null, true);
        Title tt = WitherStormPlugin.mk("IMPACT", NamedTextColor.WHITE, "Everything ends here", 0, 50, 20);
        for (Player p : Bukkit.getOnlinePlayers()) {
            p.playSound(p.getLocation(), Sound.ENTITY_GENERIC_EXPLODE, 10f, 0.5f);
            p.setAllowFlight(true);
            p.setFlying(true);
            p.setVelocity(new Vector(rnd.nextDouble() * 2 - 1, 1.2, rnd.nextDouble() * 2 - 1));
            p.showTitle(tt);
        }
        Bukkit.broadcast(Component.text("The moon has hit. The world is being erased...", NamedTextColor.DARK_RED));

        List<ChunkJob> jobs = new ArrayList<>();
        for (World w : Bukkit.getWorlds()) {
            for (Chunk c : w.getLoadedChunks()) jobs.add(new ChunkJob(w, c.getX(), c.getZ()));
        }
        final int ix = pos.getBlockX() >> 4, iz = pos.getBlockZ() >> 4;
        jobs.sort(Comparator.comparingLong((ChunkJob j) ->
                (j.w.equals(world) ? 0L : (1L << 40)) + (long) (j.cx - ix) * (j.cx - ix) + (long) (j.cz - iz) * (j.cz - iz)));
        queue.addAll(jobs);
        wipeStarted = true;
        s = S.WIPE;
    }

    /* ------------------------------------------------------------ wipe */

    void wipeTick() {
        if (queue.isEmpty()) {
            if (s == S.WIPE && wipeStarted) {
                s = S.WAIT;
                waitLeft = Math.max(1, cfg().getInt("apocalypse.remains-wait-seconds", 15)) * 20;
                buildRemains();
                Bukkit.broadcast(Component.text("Only the remains of the Wither Storm are left...", NamedTextColor.GRAY));
            }
            return;
        }
        long ms = Math.max(5, cfg().getInt("apocalypse.wipe-ms-per-tick", 30));
        long deadline = System.nanoTime() + ms * 1_000_000L;
        boolean bedrock = cfg().getBoolean("apocalypse.destroy-bedrock", true);
        while (!queue.isEmpty() && System.nanoTime() < deadline) {
            ChunkJob j = queue.peek();
            if (j.process(deadline, bedrock)) queue.poll();
        }
    }

    void buildRemains() {
        if (remains == null) return;
        int bx = remains.getBlockX(), bz = remains.getBlockZ();
        int by = Math.max(world.getMinHeight() + 40, remains.getBlockY());
        for (int y = 0; y < 26; y++) setB(bx, by + y, bz, Material.BONE_BLOCK);
        for (int y = 4; y < 22; y += 2) {
            int wdt = (int) Math.round(8 - Math.abs(y - 13) * 0.6);
            for (int a = 0; a <= 18; a++) {
                double ang = Math.PI * a / 18.0;
                int x = (int) Math.round(Math.cos(ang) * wdt);
                int z = (int) Math.round(Math.sin(ang) * wdt * 0.6);
                if (rnd.nextDouble() < 0.15) continue;
                setB(bx + x, by + y, bz + z, Material.BONE_BLOCK);
                setB(bx + x, by + y, bz - z, Material.BONE_BLOCK);
            }
        }
        for (int dx = -3; dx <= 3; dx += 3) {
            setB(bx + dx, by + 26, bz, Material.SOUL_SAND);
            setB(bx + dx, by + 27, bz, Material.WITHER_SKELETON_SKULL);
        }
        for (int dx = -2; dx <= 2; dx++) for (int dz = -2; dz <= 2; dz++) setB(bx + dx, by - 1, bz + dz, Material.SOUL_SAND);
    }

    void setB(int x, int y, int z, Material m) {
        if (y < world.getMinHeight() || y >= world.getMaxHeight()) return;
        world.getBlockAt(x, y, z).setType(m, false);
    }

    /* ------------------------------------------------------------ black hole */

    void startHole() {
        if (target == null || !target.isOnline()) target = pickTarget();
        if (target == null) { finish(); return; }
        Location tl = target.getLocation();
        double a = rnd.nextDouble() * Math.PI * 2;
        holeCenter = tl.clone().add(Math.cos(a) * 20, 0, Math.sin(a) * 20); // exactly 20 blocks away
        hole = SphereDisplay.build(pl, world, holeCenter, 6, 0.5, new Material[]{Material.BLACK_CONCRETE}, false);
        radius = 3;
        s = S.HOLE;
        Title tt = WitherStormPlugin.mk("A GALAXY OPENS", NamedTextColor.DARK_PURPLE, "Nothing escapes", 10, 60, 20);
        for (Player p : Bukkit.getOnlinePlayers()) {
            p.showTitle(tt);
            p.playSound(p.getLocation(), Sound.ENTITY_WITHER_DEATH, 4f, 0.4f);
        }
    }

    void holeTick() {
        holeT++;
        double growth = cfg().getDouble("apocalypse.hole-growth-per-tick", 0.03);
        radius = 3 + holeT * growth;
        if (holeT % 20 == 1) hole.setScale((radius + 20 * growth) / 6.0, 20);
        galaxy();

        double pull = Math.min(1.6, 0.08 + holeT * 0.0006);
        double range = 60 + radius * 4;
        for (Entity e : world.getEntities()) {
            if (e instanceof Display) continue;
            if (e.getPersistentDataContainer().has(pl.keepKey, PersistentDataType.BYTE)) continue;
            Location el = e.getLocation();
            double dx = holeCenter.getX() - el.getX(), dy = holeCenter.getY() - el.getY(), dz = holeCenter.getZ() - el.getZ();
            double dist = Math.sqrt(dx * dx + dy * dy + dz * dz);
            if (e instanceof Player p) {
                if (consumed.containsKey(p.getUniqueId())) {
                    p.setVelocity(new Vector());
                    continue;
                }
                if (dist <= radius + 1) {
                    consume(p);
                } else if (dist < range) {
                    p.setVelocity(new Vector(dx, dy, dz).normalize().multiply(pull));
                }
            } else {
                if (dist <= radius + 1) e.remove();
                else if (dist < range && !(e instanceof ArmorStand)) e.setVelocity(new Vector(dx, dy, dz).normalize().multiply(Math.min(1.5, pull + 0.2)));
            }
        }

        // eat leftover blocks
        double R = radius + 3;
        int samples = (int) (40 + radius * 6);
        boolean bedrock = cfg().getBoolean("apocalypse.destroy-bedrock", true);
        for (int i = 0; i < samples; i++) {
            double x = (rnd.nextDouble() * 2 - 1) * R, y = (rnd.nextDouble() * 2 - 1) * R, z = (rnd.nextDouble() * 2 - 1) * R;
            if (x * x + y * y + z * z > R * R) continue;
            WitherStormPlugin.breakBlock(world, holeCenter.getBlockX() + (int) x, holeCenter.getBlockY() + (int) y, holeCenter.getBlockZ() + (int) z, bedrock);
        }

        // everyone gone -> end
        boolean all = true;
        for (Player p : Bukkit.getOnlinePlayers()) {
            if (!consumed.containsKey(p.getUniqueId())) { all = false; break; }
        }
        if (all) {
            if (endT < 0) endT = 0;
            endT++;
            if (endT >= Math.max(1, cfg().getInt("apocalypse.gg-seconds", 8)) * 20) finish();
        } else {
            endT = -1;
        }
    }

    void consume(Player p) {
        consumed.put(p.getUniqueId(), holeT);
        p.teleport(holeCenter);
        p.setVelocity(new Vector());
        p.addPotionEffect(new PotionEffect(PotionEffectType.BLINDNESS, 12000, 0, false, false, false));
        p.addPotionEffect(new PotionEffect(PotionEffectType.DARKNESS, 12000, 0, false, false, false));
        p.showTitle(Title.title(
                Component.text("GG", NamedTextColor.WHITE, TextDecoration.BOLD),
                Component.empty(),
                Title.Times.times(Duration.ZERO, Duration.ofSeconds(60), Duration.ZERO)));
        p.playSound(p.getLocation(), Sound.ENTITY_WITHER_DEATH, 2f, 0.3f);
        Bukkit.broadcast(Component.text(p.getName() + " was consumed by the galaxy.", NamedTextColor.DARK_PURPLE));
    }

    void galaxy() {
        double cx = holeCenter.getX(), cy = holeCenter.getY(), cz = holeCenter.getZ();
        double tilt = Math.toRadians(20), spin = holeT * 0.03;
        for (int arm = 0; arm < 3; arm++) {
            for (int i = 0; i < 40; i++) {
                double rr = radius * 1.4 + rnd.nextDouble() * radius * 5;
                double ang = spin + arm * (Math.PI * 2 / 3) + Math.log(rr / radius) * 2.2 + (rnd.nextDouble() - 0.5) * 0.35;
                double x = Math.cos(ang) * rr, z = Math.sin(ang) * rr;
                double y = (rnd.nextDouble() - 0.5) * rr * 0.06;
                double ty = y * Math.cos(tilt) - z * Math.sin(tilt);
                double tz = y * Math.sin(tilt) + z * Math.cos(tilt);
                double k = (rr - radius * 1.4) / (radius * 5);
                Color col = k < 0.3 ? Color.fromRGB(255, 200, 120) : (k < 0.65 ? Color.fromRGB(200, 120, 255) : Color.fromRGB(120, 160, 255));
                world.spawnParticle(Particle.DUST, cx + x, cy + ty, cz + tz, 1, 0, 0, 0, 0, new Particle.DustOptions(col, 1.6f), true);
            }
        }
        for (int i = 0; i < 24; i++) {
            double ang = rnd.nextDouble() * Math.PI * 2, r = radius * 1.15;
            world.spawnParticle(Particle.END_ROD, cx + Math.cos(ang) * r, cy + (rnd.nextDouble() - 0.5) * 0.6, cz + Math.sin(ang) * r, 1, 0, 0, 0, 0, null, true);
        }
    }

    /* ------------------------------------------------------------ end */

    void finish() {
        try { cancel(); } catch (IllegalStateException ignored) { }
        if (moon != null) moon.remove();
        if (hole != null) hole.remove();
        String mode = cfg().getString("apocalypse.after-gg", "KICK").toUpperCase();
        for (Player p : new ArrayList<>(Bukkit.getOnlinePlayers())) {
            restore(p);
            if (mode.equals("KICK")) p.kick(Component.text("GG - the server was consumed.", NamedTextColor.WHITE));
            else if (mode.equals("KILL")) p.setHealth(0);
        }
        pl.apoc = null;
        if (cfg().getBoolean("apocalypse.shutdown-server-after-gg", false)) {
            Bukkit.getScheduler().runTaskLater(pl, Bukkit::shutdown, 40L);
        }
    }

    void abort() {
        try { cancel(); } catch (IllegalStateException ignored) { }
        if (moon != null) moon.remove();
        if (hole != null) hole.remove();
        for (Player p : Bukkit.getOnlinePlayers()) restore(p);
        queue.clear();
        pl.apoc = null;
    }
}

/* =====================================================================
 *  Wipes one chunk a little bit at a time (time budgeted so TPS survives)
 * ===================================================================== */
final class ChunkJob {
    final World w;
    final int cx, cz;
    Chunk chunk;
    ChunkSnapshot snap;
    boolean init, colInit;
    int col, y, top;

    ChunkJob(World w, int cx, int cz) {
        this.w = w;
        this.cx = cx;
        this.cz = cz;
    }

    /** @return true when finished (or chunk no longer loaded) */
    boolean process(long deadline, boolean bedrock) {
        if (!init) {
            if (!w.isChunkLoaded(cx, cz)) return true;
            chunk = w.getChunkAt(cx, cz);
            snap = chunk.getChunkSnapshot(true, false, false);
            init = true;
        } else if (!chunk.isLoaded()) {
            return true;
        }
        int minY = w.getMinHeight();
        int counter = 0;
        while (col < 256) {
            int lx = col & 15, lz = col >> 4;
            if (!colInit) {
                top = snap.getHighestBlockYAt(lx, lz);
                y = minY;
                colInit = true;
            }
            while (y <= top) {
                Material m = snap.getBlockType(lx, y, lz);
                if (!m.isAir() && (bedrock || m != Material.BEDROCK)) {
                    chunk.getBlock(lx, y, lz).setType(Material.AIR, false);
                }
                y++;
                if ((++counter & 31) == 0 && System.nanoTime() > deadline) return false;
            }
            col++;
            colInit = false;
        }
        for (Entity e : chunk.getEntities()) {
            if (e instanceof Player) continue;
            if (e.getPersistentDataContainer().has(WitherStormPlugin.I.keepKey, PersistentDataType.BYTE)) continue;
            e.remove();
        }
        return true;
    }
}

/* =====================================================================
 *  A sphere made of vertical block-display columns riding one invisible
 *  armor stand (used for the moon and the black hole core)
 * ===================================================================== */
final class SphereDisplay {
    final ArmorStand root;
    final List<BlockDisplay> parts = new ArrayList<>();
    final List<double[]> cols = new ArrayList<>();

    private SphereDisplay(ArmorStand root) { this.root = root; }

    static SphereDisplay build(WitherStormPlugin pl, World w, Location c, int R, double f, Material[] pal, boolean bright) {
        ArmorStand st = w.spawn(c, ArmorStand.class, a -> {
            a.setInvisible(true);
            a.setMarker(true);
            a.setGravity(false);
            a.setSilent(true);
            a.setInvulnerable(true);
            a.setPersistent(false);
            a.getPersistentDataContainer().set(pl.keepKey, PersistentDataType.BYTE, (byte) 1);
        });
        SphereDisplay s = new SphereDisplay(st);
        Random r = new Random();
        for (int dx = -R; dx <= R; dx++) {
            for (int dz = -R; dz <= R; dz++) {
                double d2 = dx * dx + dz * dz;
                if (d2 > R * R) continue;
                double h = Math.sqrt(R * R - d2);
                if (h < 0.5) h = 0.5;
                BlockData bd = pal[r.nextInt(pal.length)].createBlockData();
                BlockDisplay d = w.spawn(c, BlockDisplay.class, x -> {
                    x.setBlock(bd);
                    x.setPersistent(false);
                    x.setViewRange(6f);
                    if (bright) x.setBrightness(new Display.Brightness(15, 15));
                    x.getPersistentDataContainer().set(pl.keepKey, PersistentDataType.BYTE, (byte) 1);
                });
                s.parts.add(d);
                s.cols.add(new double[]{dx, dz, h});
                st.addPassenger(d);
            }
        }
        s.setScale(f, 0);
        return s;
    }

    void setScale(double f, int ticks) {
        for (int i = 0; i < parts.size(); i++) {
            double[] c = cols.get(i);
            BlockDisplay d = parts.get(i);
            d.setInterpolationDelay(0);
            d.setInterpolationDuration(ticks);
            d.setTransformation(new Transformation(
                    new Vector3f((float) ((c[0] - 0.5) * f), (float) (-c[2] * f), (float) ((c[1] - 0.5) * f)),
                    new Quaternionf(),
                    new Vector3f((float) f, (float) (2 * c[2] * f), (float) f),
                    new Quaternionf()));
        }
    }

    void teleport(Location l) {
        root.teleport(l, TeleportFlag.EntityState.RETAIN_PASSENGERS);
    }

    void remove() {
        for (BlockDisplay d : parts) if (d.isValid()) d.remove();
        parts.clear();
        if (root.isValid()) root.remove();
    }
}
