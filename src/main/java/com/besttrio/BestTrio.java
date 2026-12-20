package com.besttrio;

import org.bukkit.*;
import org.bukkit.block.Block;
import org.bukkit.command.*;
import org.bukkit.enchantments.Enchantment;
import org.bukkit.entity.*;
import org.bukkit.event.*;
import org.bukkit.event.block.Action;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.entity.EntityExplodeEvent;
import org.bukkit.event.player.*;
import org.bukkit.inventory.*;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.scheduler.BukkitTask;
import org.bukkit.util.RayTraceResult;
import org.bukkit.util.Vector;

import java.util.*;
import java.util.concurrent.ConcurrentHashMap;

public final class BestTrio extends JavaPlugin implements Listener, TabCompleter, CommandExecutor {
    private NamespacedKey itemKey;
    private boolean armourSmp;
    private boolean grace;
    private long graceEnd;

    private final Map<UUID, Long> flightCooldown = new ConcurrentHashMap<>();
    private final Map<UUID, Long> orbitalCooldown = new ConcurrentHashMap<>();
    private final Map<UUID, Long> flightEnds = new ConcurrentHashMap<>();
    private final Map<UUID, Long> lastSneak = new ConcurrentHashMap<>();
    private final Map<UUID, Location> orbitalTargets = new ConcurrentHashMap<>();
    private final Map<UUID, BukkitTask> strikes = new ConcurrentHashMap<>();
    private final Set<UUID> flightOwned = ConcurrentHashMap.newKeySet();
    private final Set<UUID> protectedFall = ConcurrentHashMap.newKeySet();
    private final Set<UUID> ownTnt = ConcurrentHashMap.newKeySet();

    private BukkitTask rgbTask;
    private BukkitTask graceTask;

    @Override
    public void onEnable() {
        saveDefaultConfig();
        itemKey = new NamespacedKey(this, "besttrio_armour");
        getServer().getPluginManager().registerEvents(this, this);
        PluginCommand command = getCommand("besttrio");
        if (command == null) {
            getLogger().severe("Command 'besttrio' is missing from plugin.yml");
            getServer().getPluginManager().disablePlugin(this);
            return;
        }
        command.setExecutor(this);
        command.setTabCompleter(this);
        armourSmp = getConfig().getBoolean("state.armours", false);
        registerRecipes();
        startRgb();
        getLogger().info("BestTrio enabled.");
    }

    @Override
    public void onDisable() {
        if (rgbTask != null) rgbTask.cancel();
        if (graceTask != null) graceTask.cancel();
        for (BukkitTask task : strikes.values()) task.cancel();
        for (World world : Bukkit.getWorlds()) {
            for (Entity entity : world.getEntities()) {
                if (entity instanceof TNTPrimed && ownTnt.contains(entity.getUniqueId())) entity.remove();
            }
        }
        for (Player player : Bukkit.getOnlinePlayers()) {
            if (flightOwned.remove(player.getUniqueId())) {
                player.setFlying(false);
                player.setAllowFlight(false);
            }
        }
    }

    private boolean admin(CommandSender sender) {
        if (sender instanceof Player player && !player.isOp()) {
            sender.sendMessage(ChatColor.RED + "Only OP players can use BestTrio commands.");
            return false;
        }
        return true;
    }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        if (!admin(sender)) return true;

        if (args.length == 0 || args[0].equalsIgnoreCase("help")) {
            sender.sendMessage(ChatColor.AQUA + "BestTrio commands:");
            sender.sendMessage(ChatColor.YELLOW + "/besttrio give <reachhelmet|infernochestplate|orbitleggings|flightboots|all> [player]");
            sender.sendMessage(ChatColor.YELLOW + "/besttrio Armours <start|stop>");
            sender.sendMessage(ChatColor.YELLOW + "/besttrio grace <start 5min|10min|15min|30min|stop>");
            sender.sendMessage(ChatColor.YELLOW + "/besttrio SMP border <start|stop|open>");
            sender.sendMessage(ChatColor.YELLOW + "/besttrio reload");
            return true;
        }

        switch (args[0].toLowerCase(Locale.ROOT)) {
            case "reload" -> {
                reloadConfig();
                sender.sendMessage(ChatColor.GREEN + "BestTrio config reloaded.");
            }
            case "give" -> {
                if (args.length < 2) {
                    sender.sendMessage(ChatColor.RED + "Usage: /besttrio give <armour|all> [player]");
                    return true;
                }
                Player target = args.length >= 3 ? Bukkit.getPlayerExact(args[2])
                        : (sender instanceof Player player ? player : null);
                if (target == null) {
                    sender.sendMessage(ChatColor.RED + "Specify an online player.");
                    return true;
                }
                if (args[1].equalsIgnoreCase("all")) {
                    for (String id : armourIds()) giveOrDrop(target, createArmour(id));
                } else {
                    ItemStack item = createArmour(args[1].toLowerCase(Locale.ROOT));
                    if (item == null) {
                        sender.sendMessage(ChatColor.RED + "Unknown armour.");
                        return true;
                    }
                    giveOrDrop(target, item);
                }
                sender.sendMessage(ChatColor.GREEN + "BestTrio armour given to " + target.getName() + ".");
            }
            case "armours" -> {
                if (args.length < 2) return true;
                if (args[1].equalsIgnoreCase("start")) startArmours(sender);
                else if (args[1].equalsIgnoreCase("stop")) stopArmours(sender);
                else sender.sendMessage(ChatColor.RED + "Use /besttrio Armours <start|stop>");
            }
            case "grace" -> handleGrace(sender, args);
            case "smp" -> handleBorder(sender, args);
            default -> sender.sendMessage(ChatColor.RED + "Unknown command. Use /besttrio help");
        }
        return true;
    }

    private void giveOrDrop(Player player, ItemStack item) {
        Map<Integer, ItemStack> leftovers = player.getInventory().addItem(item);
        leftovers.values().forEach(stack -> player.getWorld().dropItemNaturally(player.getLocation(), stack));
    }

    private void startArmours(CommandSender sender) {
        if (armourSmp) {
            sender.sendMessage(ChatColor.RED + "Armours SMP is already running.");
            return;
        }
        armourSmp = true;
        getConfig().set("state.armours", true);
        saveConfig();
        registerRecipes();
        Bukkit.broadcastMessage(ChatColor.GREEN + "Armours SMP started!");
        for (Player player : Bukkit.getOnlinePlayers()) {
            player.sendTitle(ChatColor.GREEN + "ARMOURS SMP STARTED", ChatColor.WHITE + "Good Luck! Craft All!", 10, 70, 20);
            player.playSound(player, Sound.UI_TOAST_CHALLENGE_COMPLETE, 1, 1);
        }
        sender.sendMessage(ChatColor.GREEN + "Armours SMP started.");
    }

    private void stopArmours(CommandSender sender) {
        if (!armourSmp) {
            sender.sendMessage(ChatColor.RED + "Armours SMP is already stopped.");
            return;
        }
        armourSmp = false;
        getConfig().set("state.armours", false);
        saveConfig();
        for (BukkitTask task : strikes.values()) task.cancel();
        strikes.clear();
        for (World world : Bukkit.getWorlds()) {
            for (Entity entity : world.getEntities()) {
                if (entity instanceof TNTPrimed && ownTnt.contains(entity.getUniqueId())) entity.remove();
            }
        }
        ownTnt.clear();
        orbitalTargets.clear();
        flightEnds.clear();
        for (Player player : Bukkit.getOnlinePlayers()) {
            removeBestTrio(player.getInventory());
            removeBestTrio(player.getEnderChest());
            if (flightOwned.remove(player.getUniqueId())) {
                player.setFlying(false);
                player.setAllowFlight(false);
            }
            player.sendTitle(ChatColor.RED + "ARMOURS SMP STOPPED", "BestTrio armour abilities disabled", 10, 70, 20);
        }
        sender.sendMessage(ChatColor.GREEN + "Armours SMP stopped; BestTrio armour removed from online players.");
    }

    private void handleGrace(CommandSender sender, String[] args) {
        if (args.length >= 2 && args[1].equalsIgnoreCase("stop")) {
            endGrace();
            return;
        }
        if (args.length < 3 || !args[1].equalsIgnoreCase("start")) {
            sender.sendMessage(ChatColor.RED + "Use /besttrio grace start <5min|10min|15min|30min> or stop");
            return;
        }
        String value = args[2].toLowerCase(Locale.ROOT).replace("min", "");
        try {
            int minutes = Integer.parseInt(value);
            if (!List.of(5, 10, 15, 30).contains(minutes)) throw new NumberFormatException();
            grace = true;
            graceEnd = System.currentTimeMillis() + minutes * 60_000L;
            if (graceTask != null) graceTask.cancel();
            graceTask = Bukkit.getScheduler().runTaskTimer(this, () -> {
                long seconds = Math.max(0, (graceEnd - System.currentTimeMillis()) / 1000);
                if (seconds <= 0) {
                    endGrace();
                } else if (seconds % 60 == 0) {
                    Bukkit.broadcastMessage(ChatColor.GREEN + "Grace Period: " + (seconds / 60) + " minute(s) remaining.");
                }
            }, 20L, 20L);
            Bukkit.broadcastMessage(ChatColor.GREEN + "GRACE PERIOD ACTIVE");
            for (Player player : Bukkit.getOnlinePlayers()) player.sendTitle(ChatColor.GREEN + "GRACE PERIOD ACTIVE", "", 5, 40, 5);
        } catch (NumberFormatException ex) {
            sender.sendMessage(ChatColor.RED + "Use 5min, 10min, 15min or 30min.");
        }
    }

    private void endGrace() {
        grace = false;
        if (graceTask != null) graceTask.cancel();
        Bukkit.broadcastMessage(ChatColor.RED + "GRACE PERIOD ENDED! PVP ENABLED!");
        for (Player player : Bukkit.getOnlinePlayers()) {
            player.sendTitle(ChatColor.RED + "PVP ENABLED!", "", 5, 50, 10);
            player.playSound(player, Sound.ENTITY_WITHER_SPAWN, 1, 1);
        }
    }

    private void handleBorder(CommandSender sender, String[] args) {
        if (args.length < 3 || !args[1].equalsIgnoreCase("border")) {
            sender.sendMessage(ChatColor.RED + "Use /besttrio SMP border <start|stop|open>");
            return;
        }
        World world = sender instanceof Player player ? player.getWorld() : Bukkit.getWorlds().get(0);
        WorldBorder border = world.getWorldBorder();
        switch (args[2].toLowerCase(Locale.ROOT)) {
            case "start" -> {
                getConfig().set("border.previous-size", border.getSize());
                getConfig().set("border.previous-x", border.getCenter().getX());
                getConfig().set("border.previous-z", border.getCenter().getZ());
                getConfig().set("border.world", world.getName());
                saveConfig();
                border.setCenter(world.getSpawnLocation());
                border.setSize(32);
                sender.sendMessage(ChatColor.GREEN + "32x32 border started.");
            }
            case "stop" -> {
                String worldName = getConfig().getString("border.world", "");
                World previousWorld = Bukkit.getWorld(worldName);
                if (previousWorld == null || !getConfig().contains("border.previous-size")) {
                    sender.sendMessage(ChatColor.RED + "No saved border settings.");
                    return;
                }
                WorldBorder old = previousWorld.getWorldBorder();
                old.setCenter(getConfig().getDouble("border.previous-x"), getConfig().getDouble("border.previous-z"));
                old.setSize(getConfig().getDouble("border.previous-size"));
                sender.sendMessage(ChatColor.GREEN + "Previous border restored.");
            }
            case "open" -> {
                for (Player player : Bukkit.getOnlinePlayers()) {
                    player.sendTitle(ChatColor.BLUE + "SMP STARTING ......", "", 10, 80, 20);
                    player.playSound(player, Sound.ENTITY_ENDER_DRAGON_GROWL, 1, 1);
                }
                border.setSize(getConfig().getDouble("smp.final-border-size", 500),
                        getConfig().getLong("smp.border-expand-seconds", 120));
            }
            default -> sender.sendMessage(ChatColor.RED + "Unknown border option.");
        }
    }

    private List<String> armourIds() {
        return List.of("reachhelmet", "infernochestplate", "orbitleggings", "flightboots");
    }

    private ItemStack createArmour(String id) {
        Material material;
        String display;
        switch (id) {
            case "reachhelmet" -> { material = Material.NETHERITE_HELMET; display = ChatColor.AQUA + "REACH HELMET"; }
            case "infernochestplate" -> { material = Material.NETHERITE_CHESTPLATE; display = ChatColor.GOLD + "INFERNO CHESTPLATE"; }
            case "orbitleggings" -> { material = Material.NETHERITE_LEGGINGS; display = ChatColor.LIGHT_PURPLE + "ORBITAL LEGGINGS"; }
            case "flightboots" -> { material = Material.NETHERITE_BOOTS; display = ChatColor.AQUA + "FLIGHT BOOTS"; }
            default -> { return null; }
        }
        ItemStack item = new ItemStack(material);
        ItemMeta meta = item.getItemMeta();
        meta.setDisplayName(display);
        meta.setUnbreakable(true);
        meta.addEnchant(Enchantment.PROTECTION, 10, true);
        meta.getPersistentDataContainer().set(itemKey, PersistentDataType.STRING, id);
        item.setItemMeta(meta);
        return item;
    }

    private boolean isBestTrio(ItemStack item) {
        return item != null && item.hasItemMeta()
                && item.getItemMeta().getPersistentDataContainer().has(itemKey, PersistentDataType.STRING);
    }

    private String armourId(ItemStack item) {
        if (!isBestTrio(item)) return "";
        return item.getItemMeta().getPersistentDataContainer().get(itemKey, PersistentDataType.STRING);
    }

    private void removeBestTrio(Inventory inventory) {
        for (int slot = 0; slot < inventory.getSize(); slot++) {
            if (isBestTrio(inventory.getItem(slot))) inventory.setItem(slot, null);
        }
    }

    private void registerRecipes() {
        for (String id : armourIds()) Bukkit.removeRecipe(new NamespacedKey(this, id));
        if (!armourSmp) return;

        addRecipe("reachhelmet", new String[]{"NNN", "EHI", "ND "},
                Map.of('N', Material.NETHER_STAR, 'E', Material.ENDER_EYE, 'H', Material.NETHERITE_HELMET,
                        'I', Material.NETHERITE_INGOT, 'D', Material.DIAMOND));
        addRecipe("infernochestplate", new String[]{"DID", "ECE", "IBD"},
                Map.of('D', Material.DIAMOND_BLOCK, 'I', Material.NETHERITE_INGOT, 'E', Material.ENDER_EYE,
                        'C', Material.NETHERITE_CHESTPLATE, 'B', Material.NETHERITE_BLOCK));
        // This pattern uses five diamond blocks. Change the pattern if your final recipe should use four.
        addRecipe("orbitleggings", new String[]{"DCD", "CGC", "DBD"},
                Map.of('D', Material.DIAMOND_BLOCK, 'C', Material.END_CRYSTAL, 'G', Material.NETHERITE_LEGGINGS,
                        'B', Material.BREEZE_ROD));
        addRecipe("flightboots", new String[]{"BNB", "ESN", "BPN"},
                Map.of('B', Material.NETHERITE_BLOCK, 'N', Material.NETHER_STAR, 'E', Material.ELYTRA,
                        'S', Material.NETHERITE_BOOTS, 'P', Material.ENDER_PEARL));
    }

    private void addRecipe(String id, String[] shape, Map<Character, Material> ingredients) {
        ShapedRecipe recipe = new ShapedRecipe(new NamespacedKey(this, id), createArmour(id));
        recipe.shape(shape);
        ingredients.forEach(recipe::setIngredient);
        Bukkit.addRecipe(recipe);
    }

    private void startRgb() {
        rgbTask = Bukkit.getScheduler().runTaskTimer(this, () -> {
            if (!armourSmp || !getConfig().getBoolean("rgb.enabled", true)) return;
            float hue = (System.currentTimeMillis() % 6000) / 6000f;
            int rgb = java.awt.Color.HSBtoRGB(hue, 1f, 1f);
            Color color = Color.fromRGB(rgb & 0xFFFFFF);
            for (Player player : Bukkit.getOnlinePlayers()) {
                boolean wearing = false;
                for (ItemStack item : player.getInventory().getArmorContents()) {
                    if (isBestTrio(item)) wearing = true;
                }
                if (wearing) {
                    player.getWorld().spawnParticle(Particle.DUST, player.getLocation().add(0, 1, 0),
                            getConfig().getInt("rgb.particle-count", 2), .35, .55, .35, 0,
                            new Particle.DustOptions(color, 1.3f));
                }
            }
        }, 1L, Math.max(2L, getConfig().getLong("rgb.update-ticks", 4L)));
    }

    // Inferno Chestplate: bonus damage and flame hit particles.
    @EventHandler
    public void onDamage(EntityDamageByEntityEvent event) {
        if (grace && event.getEntity() instanceof Player && event.getDamager() instanceof Player) {
            event.setCancelled(true);
            return;
        }
        if (!armourSmp || !(event.getDamager() instanceof Player attacker)) return;
        if (armourId(attacker.getInventory().getChestplate()).equals("infernochestplate")) {
            event.setDamage(event.getDamage() + getConfig().getDouble("inferno.bonus-damage", 6.0));
            event.getEntity().getWorld().spawnParticle(Particle.FLAME,
                    event.getEntity().getLocation().add(0, 1, 0), 18, .3, .5, .3, .03);
        }
    }

    // Reach Helmet: on a swing, perform a server-side ray trace out to 15 blocks.
    // This can hit targets beyond vanilla reach; it cannot change the client's vanilla reach display.
    @EventHandler
    public void onSwing(PlayerAnimationEvent event) {
        if (!armourSmp || event.getAnimationType() != PlayerAnimationType.ARM_SWING) return;
        Player player = event.getPlayer();
        if (!armourId(player.getInventory().getHelmet()).equals("reachhelmet")) return;
        RayTraceResult result = player.getWorld().rayTraceEntities(
                player.getEyeLocation(), player.getEyeLocation().getDirection(), 15.0, 0.5,
                entity -> entity != player && entity instanceof LivingEntity && !entity.isDead());
        if (result == null || result.getHitEntity() == null) return;
        Entity target = result.getHitEntity();
        if (target.getLocation().distanceSquared(player.getLocation()) < 25) return; // let normal melee handle close targets
        if (target instanceof LivingEntity living) {
            living.damage(getConfig().getDouble("reach.damage", 4.0), player);
            living.getWorld().spawnParticle(Particle.CRIT, living.getLocation().add(0, 1, 0), 12, .25, .35, .25, .1);
            player.playSound(player, Sound.ENTITY_PLAYER_ATTACK_SWEEP, .8f, 1.2f);
        }
    }

    // Orbital Leggings: double-sneak to aim at a block, then right-click to confirm.
    @EventHandler
    public void onSneak(PlayerToggleSneakEvent event) {
        if (!armourSmp || !event.isSneaking()) return;
        Player player = event.getPlayer();
        if (!armourId(player.getInventory().getLeggings()).equals("orbitleggings")) return;
        long now = System.currentTimeMillis();
        long previous = lastSneak.getOrDefault(player.getUniqueId(), 0L);
        lastSneak.put(player.getUniqueId(), now);
        if (now - previous > 450L) return;

        if (orbitalCooldown.getOrDefault(player.getUniqueId(), 0L) > now) {
            player.sendMessage(ChatColor.RED + "Orbital Strike cooldown: "
                    + ((orbitalCooldown.get(player.getUniqueId()) - now) / 1000) + "s");
            return;
        }
        RayTraceResult hit = player.getWorld().rayTraceBlocks(player.getEyeLocation(),
                player.getEyeLocation().getDirection(), 80.0, FluidCollisionMode.NEVER, true);
        if (hit == null || hit.getHitBlock() == null) {
            player.sendMessage(ChatColor.RED + "Look at a block within 80 blocks and double-sneak again.");
            return;
        }
        Location target = hit.getHitBlock().getLocation().add(.5, 1, .5);
        orbitalTargets.put(player.getUniqueId(), target);
        player.sendMessage(ChatColor.LIGHT_PURPLE + "Orbital target locked. Right-click to confirm the strike.");
        player.playSound(player, Sound.BLOCK_BEACON_POWER_SELECT, 1, 1.5f);
    }

    @EventHandler
    public void onOrbitalConfirm(PlayerInteractEvent event) {
        if (event.getAction() != Action.RIGHT_CLICK_AIR && event.getAction() != Action.RIGHT_CLICK_BLOCK) return;
        Player player = event.getPlayer();
        if (!armourSmp || !armourId(player.getInventory().getLeggings()).equals("orbitleggings")) return;
        Location target = orbitalTargets.remove(player.getUniqueId());
        if (target == null) return;
        event.setCancelled(true);
        long now = System.currentTimeMillis();
        if (orbitalCooldown.getOrDefault(player.getUniqueId(), 0L) > now) {
            player.sendMessage(ChatColor.RED + "Orbital Strike is on cooldown.");
            return;
        }
        orbitalCooldown.put(player.getUniqueId(), now + getConfig().getLong("orbital.cooldown-seconds", 600) * 1000L);
        player.sendMessage(ChatColor.LIGHT_PURPLE + "ORBITAL STRIKE INCOMING! 3 seconds...");
        player.getWorld().playSound(target, Sound.ENTITY_WITHER_SPAWN, 2, .7f);
        BukkitTask task = Bukkit.getScheduler().runTaskLater(this, () -> launchOrbitalStrike(player, target), 60L);
        strikes.put(player.getUniqueId(), task);
    }

    private void launchOrbitalStrike(Player attacker, Location target) {
        if (!armourSmp || !attacker.isOnline()) return;
        World world = target.getWorld();
        if (world == null) return;
        attacker.sendMessage(ChatColor.LIGHT_PURPLE + "Orbital Strike launched!");
        // The strike zone is a 128 x 128 block square (8 x 8 chunks) centred on the selected target.
        int radius = 64;
        int count = getConfig().getInt("orbital.tnt-count", 9);
        count = Math.max(1, Math.min(25, count));
        Random random = new Random();
        for (int i = 0; i < count; i++) {
            double dx = random.nextDouble(-radius, radius);
            double dz = random.nextDouble(-radius, radius);
            Location spawn = target.clone().add(dx, 35 + random.nextInt(20), dz);
            if (!world.isChunkLoaded(spawn.getBlockX() >> 4, spawn.getBlockZ() >> 4)) {
                world.getChunkAt(spawn).load();
            }
            TNTPrimed tnt = world.spawn(spawn, TNTPrimed.class);
            tnt.setFuseTicks(80);
            tnt.setSource(attacker);
            ownTnt.add(tnt.getUniqueId());
        }
    }

    @EventHandler
    public void onTntExplode(EntityExplodeEvent event) {
        if (!(event.getEntity() instanceof TNTPrimed tnt) || !ownTnt.remove(tnt.getUniqueId())) return;
        if (!getConfig().getBoolean("orbital.block-damage", true)) {
            event.blockList().clear();
        }
    }

    // Flight Boots: allow the normal double-jump toggle to activate timed flight.
    @EventHandler
    public void onMove(PlayerMoveEvent event) {
        if (!armourSmp) return;
        Player player = event.getPlayer();
        UUID id = player.getUniqueId();
        boolean hasBoots = armourId(player.getInventory().getBoots()).equals("flightboots");

        if (!hasBoots && !flightOwned.contains(id) && player.getAllowFlight() && !player.isOp()) {
            // Do not interfere with server-granted flight.
            return;
        }
        if (hasBoots && !flightOwned.contains(id) && player.isOnGround()
                && flightCooldown.getOrDefault(id, 0L) <= System.currentTimeMillis()) {
            player.setAllowFlight(true);
        }
        if (!hasBoots && !flightOwned.contains(id) && player.getAllowFlight() && !player.isOp()) {
            player.setAllowFlight(false);
        }
        if (flightOwned.contains(id) && flightEnds.getOrDefault(id, 0L) <= System.currentTimeMillis()) {
            player.setFlying(false);
            player.setAllowFlight(false);
            flightOwned.remove(id);
            flightEnds.remove(id);
            protectedFall.add(id);
            player.sendMessage(ChatColor.RED + "Flight time ended. Your next fall is protected.");
        }
    }

    @EventHandler
    public void onToggleFlight(PlayerToggleFlightEvent event) {
        Player player = event.getPlayer();
        if (!armourSmp || !armourId(player.getInventory().getBoots()).equals("flightboots")
                || flightOwned.contains(player.getUniqueId())) return;

        UUID id = player.getUniqueId();
        long now = System.currentTimeMillis();
        long cooldown = flightCooldown.getOrDefault(id, 0L);
        if (cooldown > now) {
            event.setCancelled(true);
            player.setAllowFlight(false);
            player.sendMessage(ChatColor.RED + "Flight cooldown: " + ((cooldown - now) / 1000) + "s");
            return;
        }

        event.setCancelled(true);
        flightOwned.add(id);
        flightEnds.put(id, now + getConfig().getLong("flight.duration-seconds", 300) * 1000L);
        flightCooldown.put(id, now + getConfig().getLong("flight.cooldown-seconds", 600) * 1000L);
        player.setAllowFlight(true);
        player.setFlying(true);
        player.sendMessage(ChatColor.GREEN + "Flight activated for 5 minutes!");
        player.playSound(player, Sound.ENTITY_ENDER_DRAGON_FLAP, 1, 1.2f);
    }

    @EventHandler
    public void onFall(org.bukkit.event.entity.EntityDamageEvent event) {
        if (event.getEntity() instanceof Player player
                && event.getCause() == org.bukkit.event.entity.EntityDamageEvent.DamageCause.FALL
                && protectedFall.remove(player.getUniqueId())) {
            event.setCancelled(true);
        }
    }

    @EventHandler
    public void onJoin(PlayerJoinEvent event) {
        Player player = event.getPlayer();
        if (!armourSmp) {
            removeBestTrio(player.getInventory());
            removeBestTrio(player.getEnderChest());
        } else if (armourId(player.getInventory().getBoots()).equals("flightboots") && player.isOnGround()) {
            player.setAllowFlight(true);
        }
    }

    @Override
    public List<String> onTabComplete(CommandSender sender, Command command, String alias, String[] args) {
        if (sender instanceof Player player && !player.isOp()) return List.of();
        List<String> options = new ArrayList<>();
        if (args.length == 1) options.addAll(List.of("help", "reload", "give", "Armours", "SMP", "grace"));
        else if (args.length == 2) {
            switch (args[0].toLowerCase(Locale.ROOT)) {
                case "give" -> { options.addAll(armourIds()); options.add("all"); }
                case "armours" -> options.addAll(List.of("start", "stop"));
                case "smp" -> options.add("border");
                case "grace" -> options.addAll(List.of("start", "stop"));
            }
        } else if (args.length == 3) {
            if (args[0].equalsIgnoreCase("give")) Bukkit.getOnlinePlayers().forEach(p -> options.add(p.getName()));
            if (args[0].equalsIgnoreCase("smp")) options.addAll(List.of("start", "stop", "open"));
            if (args[0].equalsIgnoreCase("grace")) options.addAll(List.of("5min", "10min", "15min", "30min"));
        }
        String prefix = args[args.length - 1].toLowerCase(Locale.ROOT);
        options.removeIf(option -> !option.toLowerCase(Locale.ROOT).startsWith(prefix));
        return options;
    }
}
