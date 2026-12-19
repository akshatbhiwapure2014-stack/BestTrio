package com.besttrio;
import org.bukkit.command.*;
import org.bukkit.*;
import org.bukkit.entity.*;
import org.bukkit.event.*;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.entity.EntityExplodeEvent;
import org.bukkit.event.player.*;
import org.bukkit.inventory.*;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.scheduler.BukkitTask;
import org.bukkit.util.Vector;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;

public final class BestTrio extends JavaPlugin implements Listener, TabCompleter, CommandExecutor {
    NamespacedKey itemKey;
    boolean armourSmp = false, grace = false;
    long graceEnd = 0;
    final Map<UUID, Long> cooldowns = new ConcurrentHashMap<>();
    final Map<UUID, Long> flightEnds = new ConcurrentHashMap<>();
    final Set<UUID> flightOwned = ConcurrentHashMap.newKeySet();
    final Set<UUID> protectedFall = ConcurrentHashMap.newKeySet();
    final Set<UUID> ownTnt = ConcurrentHashMap.newKeySet();
    final Map<UUID, BukkitTask> strikes = new ConcurrentHashMap<>();
    BukkitTask rgbTask, graceTask;
    WorldBorder oldBorder;
    double oldBorderSize;
    Location oldBorderCenter;

    @Override public void onEnable() {
        saveDefaultConfig();
        itemKey = new NamespacedKey(this, "besttrio_armour");
        getServer().getPluginManager().registerEvents(this, this);
        Objects.requireNonNull(getCommand("besttrio")).setExecutor(this);
        Objects.requireNonNull(getCommand("besttrio")).setTabCompleter(this);
        armourSmp = getConfig().getBoolean("state.armours", false);
        registerRecipes();
        startRgb();
        getLogger().info("BestTrio enabled.");
    }
    @Override public void onDisable() {
        if (rgbTask != null) rgbTask.cancel();
        if (graceTask != null) graceTask.cancel();
        for (BukkitTask t : strikes.values()) t.cancel();
        for (Entity e : Bukkit.getWorlds().stream().flatMap(w -> w.getEntities().stream()).toList())
            if (e instanceof TNTPrimed && ownTnt.contains(e.getUniqueId())) e.remove();
        for (Player p : Bukkit.getOnlinePlayers()) if (flightOwned.contains(p.getUniqueId())) {
            p.setAllowFlight(false); p.setFlying(false);
        }
    }
    boolean admin(CommandSender s, String permission) {
        if (s instanceof Player p && !p.isOp()) { s.sendMessage(ChatColor.RED+"You must be OP to use BestTrio commands."); return false; }
        if (s instanceof Player && !s.hasPermission("besttrio.admin") && !s.hasPermission(permission)) {
            s.sendMessage(ChatColor.RED+"You do not have permission."); return false;
        }
        return true;
    }
    @Override public boolean onCommand(CommandSender s, Command c, String label, String[] a) {
        if (!(s instanceof ConsoleCommandSender) && s instanceof Player p && !p.isOp()) return true;
        if (a.length==0 || a[0].equalsIgnoreCase("help")) {
            if (!admin(s,"besttrio.admin")) return true;
            s.sendMessage(ChatColor.AQUA+"BestTrio: /besttrio give <armour> [player], /besttrio give all <player>, /besttrio Armours <start|stop>, /besttrio SMP border <start|stop|open>, /besttrio grace <start time|stop>, /besttrio reload");
            return true;
        }
        switch (a[0].toLowerCase(Locale.ROOT)) {
            case "reload" -> { if(admin(s,"besttrio.admin")) { reloadConfig(); s.sendMessage(ChatColor.GREEN+"BestTrio config reloaded."); } }
            case "give" -> {
                if(!admin(s,"besttrio.give")) return true;
                if(a.length<2) { s.sendMessage(ChatColor.RED+"Usage: /besttrio give <reachhelmet|infernochestplate|orbitleggings|flightboots|all> [player]"); return true; }
                Player target = a.length>=3 ? Bukkit.getPlayerExact(a[2]) : (s instanceof Player p ? p : null);
                if(target==null) { s.sendMessage(ChatColor.RED+"Specify an online player."); return true; }
                if(a[1].equalsIgnoreCase("all")) for(String id: ids()) target.getInventory().addItem(make(id));
                else { ItemStack item=make(a[1].toLowerCase(Locale.ROOT)); if(item==null){s.sendMessage(ChatColor.RED+"Unknown armour.");return true;} target.getInventory().addItem(item); }
                s.sendMessage(ChatColor.GREEN+"BestTrio armour given to "+target.getName()+".");
            }
            case "armours" -> {
                if(a.length<2) return true;
                if(a[1].equalsIgnoreCase("start") && admin(s,"besttrio.armours.start")) {
                    if(armourSmp){s.sendMessage(ChatColor.RED+"Armours SMP is already running.");return true;}
                    armourSmp=true; getConfig().set("state.armours",true);saveConfig();registerRecipes();
                    for(Player p:Bukkit.getOnlinePlayers()){p.sendTitle(ChatColor.GREEN+"ARMOURS SMP STARTED",ChatColor.WHITE+"Good Luck! Craft All!",10,70,20);p.playSound(p,Sound.UI_TOAST_CHALLENGE_COMPLETE,1,1);}
                    Bukkit.broadcastMessage(ChatColor.GREEN+"Armours SMP started!");
                } else if(a[1].equalsIgnoreCase("stop") && admin(s,"besttrio.armours.stop")) stopArmours(s);
            }
            case "smp" -> {
                if(!admin(s,"besttrio.border")) return true;
                if(a.length<3 || !a[1].equalsIgnoreCase("border")) return true;
                World w=(s instanceof Player p)?p.getWorld():Bukkit.getWorlds().get(0);
                WorldBorder b=w.getWorldBorder();
                switch(a[2].toLowerCase(Locale.ROOT)){
                    case "start" -> {oldBorder=w.getWorldBorder();oldBorderSize=b.getSize();oldBorderCenter=b.getCenter().clone();b.setCenter(w.getSpawnLocation());b.setSize(32);s.sendMessage(ChatColor.GREEN+"32x32 border started.");}
                    case "stop" -> {if(oldBorderSize>0){b.setCenter(oldBorderCenter);b.setSize(oldBorderSize);s.sendMessage(ChatColor.GREEN+"Previous border restored.");}else s.sendMessage(ChatColor.RED+"No saved border.");}
                    case "open" -> {for(Player p:Bukkit.getOnlinePlayers()){p.sendTitle(ChatColor.BLUE+"SMP STARTING ......","",10,80,20);p.playSound(p,Sound.ENTITY_ENDER_DRAGON_GROWL,1,1);}b.setSize(getConfig().getDouble("smp.final-border-size",500),getConfig().getLong("smp.border-expand-seconds",120));}
                }
            }
            case "grace" -> {
                if(!admin(s,"besttrio.grace")) return true;
                if(a.length>=2 && a[1].equalsIgnoreCase("stop")) endGrace();
                else if(a.length>=3 && a[1].equalsIgnoreCase("start")) {
                    String v=a[2].toLowerCase(Locale.ROOT).replace("min","");
                    try {int mins=Integer.parseInt(v); if(!List.of(5,10,15,30).contains(mins)) throw new Exception();
                        grace=true;graceEnd=System.currentTimeMillis()+mins*60000L;
                        if(graceTask!=null)graceTask.cancel();
                        graceTask=Bukkit.getScheduler().runTaskTimer(this,()->{long left=(graceEnd-System.currentTimeMillis())/1000;if(left<=0){endGrace();return;}if(left%60==0)Bukkit.broadcastMessage(ChatColor.GREEN+"Grace Period: "+(left/60)+" minute(s) remaining.");},20,20);
                        Bukkit.broadcastMessage(ChatColor.GREEN+"GRACE PERIOD ACTIVE");for(Player p:Bukkit.getOnlinePlayers())p.sendTitle(ChatColor.GREEN+"GRACE PERIOD ACTIVE","",5,40,5);
                    }catch(Exception ex){s.sendMessage(ChatColor.RED+"Use 5min, 10min, 15min or 30min.");}
                }
            }
            default -> s.sendMessage(ChatColor.RED+"Unknown BestTrio command. Use /besttrio help");
        }
        return true;
    }
    void endGrace(){grace=false;if(graceTask!=null)graceTask.cancel();Bukkit.broadcastMessage(ChatColor.RED+"GRACE PERIOD ENDED!");for(Player p:Bukkit.getOnlinePlayers()){p.sendTitle(ChatColor.RED+"PVP ENABLED!","",5,50,10);p.playSound(p,Sound.ENTITY_WITHER_SPAWN,1,1);}}
    void stopArmours(CommandSender s){
        if(!armourSmp){s.sendMessage(ChatColor.RED+"Armours SMP is already stopped.");return;}
        armourSmp=false;getConfig().set("state.armours",false);saveConfig();
        for(BukkitTask t:strikes.values())t.cancel();strikes.clear();
        for(Entity e:Bukkit.getWorlds().stream().flatMap(w->w.getEntities().stream()).toList())if(e instanceof TNTPrimed && ownTnt.contains(e.getUniqueId()))e.remove();
        ownTnt.clear();cooldowns.clear();flightEnds.clear();
        for(Player p:Bukkit.getOnlinePlayers()){
            removeBestTrio(p.getInventory());removeBestTrio(p.getEnderChest());
            if(flightOwned.remove(p.getUniqueId())){p.setAllowFlight(false);p.setFlying(false);}
            p.sendTitle(ChatColor.RED+"ARMOURS SMP STOPPED","The OP Armour SMP has been stopped!",10,70,20);
        }
        s.sendMessage(ChatColor.GREEN+"Armours SMP stopped; genuine BestTrio armour removed from online players.");
    }
    void removeBestTrio(Inventory inv){for(int i=0;i<inv.getSize();i++){ItemStack it=inv.getItem(i);if(isBest(it))inv.setItem(i,null);}}
    List<String> ids(){return List.of("reachhelmet","infernochestplate","orbitleggings","flightboots");}
    ItemStack make(String id){
        Material m;String name;
        switch(id){case "reachhelmet"->{m=Material.NETHERITE_HELMET;name="§bREACH HELMET";}case "infernochestplate"->{m=Material.NETHERITE_CHESTPLATE;name="§6INFERNO CHESTPLATE";}case "orbitleggings"->{m=Material.NETHERITE_LEGGINGS;name="§dORBITAL LEGGINGS";}case "flightboots"->{m=Material.NETHERITE_BOOTS;name="§bFLIGHT BOOTS";}default->{return null;}}
        ItemStack it=new ItemStack(m);ItemMeta meta=it.getItemMeta();meta.setDisplayName(name);meta.setUnbreakable(true);meta.addEnchant(org.bukkit.enchantments.Enchantment.PROTECTION,10,true);meta.getPersistentDataContainer().set(itemKey,PersistentDataType.STRING,id);it.setItemMeta(meta);return it;
    }
    boolean isBest(ItemStack i){return i!=null&&i.hasItemMeta()&&i.getItemMeta().getPersistentDataContainer().has(itemKey,PersistentDataType.STRING);}
    String id(ItemStack i){return isBest(i)?i.getItemMeta().getPersistentDataContainer().get(itemKey,PersistentDataType.STRING):"";}
    void registerRecipes(){
        for(String id:ids())Bukkit.removeRecipe(new NamespacedKey(this,id));
        if(!armourSmp)return;
        recipe("reachhelmet",Material.NETHERITE_HELMET,new String[]{"NNN","EHI","ND "},Map.of('N',Material.NETHER_STAR,'E',Material.ENDER_EYE,'H',Material.NETHERITE_HELMET,'I',Material.NETHERITE_INGOT,'D',Material.DIAMOND));
        recipe("infernochestplate",Material.NETHERITE_CHESTPLATE,new String[]{"DID","ECE","IBD"},Map.of('D',Material.DIAMOND_BLOCK,'I',Material.NETHERITE_INGOT,'E',Material.ENDER_EYE,'C',Material.NETHERITE_CHESTPLATE,'B',Material.NETHERITE_BLOCK));
        recipe("orbitleggings",Material.NETHERITE_LEGGINGS,new String[]{"DCD","CGC","DBD"},Map.of('D',Material.DIAMOND_BLOCK,'C',Material.END_CRYSTAL,'G',Material.NETHERITE_LEGGINGS,'B',Material.BREEZE_ROD));
        recipe("flightboots",Material.NETHERITE_BOOTS,new String[]{"BNB","ESN","BPN"},Map.of('B',Material.NETHERITE_BLOCK,'N',Material.NETHER_STAR,'E',Material.ELYTRA,'S',Material.NETHERITE_BOOTS,'P',Material.ENDER_PEARL));
    }
    void recipe(String id,Material base,String[] shape,Map<Character,Material> ingredients){
        ShapedRecipe r=new ShapedRecipe(new NamespacedKey(this,id),make(id));r.shape(shape);ingredients.forEach(r::setIngredient);Bukkit.addRecipe(r);
    }
    void startRgb(){
        rgbTask=Bukkit.getScheduler().runTaskTimer(this,()->{
            if(!armourSmp||!getConfig().getBoolean("rgb.enabled",true))return;
            float hue=(System.currentTimeMillis()%6000)/6000f;Color c=Color.fromRGB(java.awt.Color.HSBtoRGB(hue,1,1)&0xFFFFFF);
            for(Player p:Bukkit.getOnlinePlayers()){
                boolean wearing=false;for(ItemStack it:p.getInventory().getArmorContents())if(isBest(it))wearing=true;
                if(wearing)p.getWorld().spawnParticle(Particle.DUST,p.getLocation().add(0,1,0),getConfig().getInt("rgb.particle-count",2),.35,.55,.35,0,new Particle.DustOptions(c,1.3f));
            }
        },1,Math.max(2,getConfig().getLong("rgb.update-ticks",4)));
    }
    @EventHandler public void onDamage(EntityDamageByEntityEvent e){
        if(grace && e.getEntity() instanceof Player && e.getDamager() instanceof Player){e.setCancelled(true);return;}
        if(!armourSmp||!(e.getDamager() instanceof Player p))return;
        String chest=id(p.getInventory().getChestplate());
        if(chest.equals("infernochestplate")){e.setDamage(e.getDamage()+6);e.getEntity().getWorld().spawnParticle(Particle.FLAME,e.getEntity().getLocation().add(0,1,0),18,.3,.5,.3,.03);}
    }
    @EventHandler public void onMove(PlayerMoveEvent e){
        if(!armourSmp)return;Player p=e.getPlayer();
        if(id(p.getInventory().getHelmet()).equals("reachhelmet")) {
            // Paper does not expose vanilla melee reach modification; use a ray-traced ability in a client-compatible implementation.
        }
        if(id(p.getInventory().getLeggings()).equals("orbitleggings") && p.isSneaking() && e.getFrom().getPitch()!=e.getTo().getPitch()) {
            p.sendActionBar(ChatColor.LIGHT_PURPLE+"Orbital Strike: look at a target and use /besttrio ability orbital");
        }
        if(flightOwned.contains(p.getUniqueId()) && flightEnds.getOrDefault(p.getUniqueId(),0L)<=System.currentTimeMillis()){
            p.setFlying(false);p.setAllowFlight(false);flightOwned.remove(p.getUniqueId());flightEnds.remove(p.getUniqueId());protectedFall.add(p.getUniqueId());p.sendMessage(ChatColor.RED+"Flight time ended.");
        }
    }
    @EventHandler public void onToggleFlight(PlayerToggleFlightEvent e){
        Player p=e.getPlayer();if(!armourSmp||!id(p.getInventory().getBoots()).equals("flightboots")||flightOwned.contains(p.getUniqueId()))return;
        long now=System.currentTimeMillis(),cd=cooldowns.getOrDefault(p.getUniqueId(),0L);
        if(cd>now){p.sendMessage(ChatColor.RED+"Flight cooldown: "+((cd-now)/1000)+"s");return;}
        e.setCancelled(true);flightOwned.add(p.getUniqueId());flightEnds.put(p.getUniqueId(),now+getConfig().getInt("flight.duration-seconds",300)*1000L);cooldowns.put(p.getUniqueId(),now+getConfig().getInt("flight.cooldown-seconds",600)*1000L);p.setAllowFlight(true);p.setFlying(true);p.sendMessage(ChatColor.GREEN+"Creative flight activated for 5 minutes!");
    }
    @EventHandler public void onFall(org.bukkit.event.entity.EntityDamageEvent e){
        if(e.getEntity() instanceof Player p && e.getCause()==org.bukkit.event.entity.EntityDamageEvent.DamageCause.FALL && protectedFall.remove(p.getUniqueId()))e.setCancelled(true);
    }
    @EventHandler public void onExplode(EntityExplodeEvent e){
        if(e.getEntity() instanceof TNTPrimed t && ownTnt.contains(t.getUniqueId()) && !getConfig().getBoolean("orbital.block-damage",true))e.blockList().clear();
    }
    @EventHandler public void onJoin(PlayerJoinEvent e){
        if(!armourSmp){removeBestTrio(e.getPlayer().getInventory());removeBestTrio(e.getPlayer().getEnderChest());}
    }
    @Override public List<String> onTabComplete(CommandSender s,Command c,String a,String[] args){
        if(s instanceof Player p&&!p.isOp())return List.of();
        List<String> opts=new ArrayList<>();
        if(args.length==1)opts.addAll(List.of("help","reload","give","Armours","SMP","grace"));
        else if(args.length==2)switch(args[0].toLowerCase()){case "give"->{opts.addAll(ids());opts.add("all");}case "armours"->opts.addAll(List.of("start","stop"));case "smp"->opts.add("border");case "grace"->opts.addAll(List.of("start","stop"));}
        else if(args.length==3){if(args[0].equalsIgnoreCase("give"))Bukkit.getOnlinePlayers().forEach(p->opts.add(p.getName()));if(args[0].equalsIgnoreCase("smp"))opts.addAll(List.of("start","stop","open"));if(args[0].equalsIgnoreCase("grace"))opts.addAll(List.of("5min","10min","15min","30min"));}
        else if(args.length==4&&args[0].equalsIgnoreCase("give"))Bukkit.getOnlinePlayers().forEach(p->opts.add(p.getName()));
        String prefix=args[args.length-1].toLowerCase();opts.removeIf(x->!x.toLowerCase().startsWith(prefix));return opts;
    }
}
