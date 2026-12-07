package dev.pickpocket;

import net.kyori.adventure.text.Component;
import org.bukkit.Bukkit;
import org.bukkit.ChatColor;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.OfflinePlayer;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryCloseEvent;
import org.bukkit.event.player.PlayerInteractEntityEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryHolder;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.inventory.meta.SkullMeta;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.event.block.Action;

import java.util.*;

public final class PickpocketPlugin extends JavaPlugin implements Listener {
    private NamespacedKey pouchKey;
    private final Map<UUID, Long> cooldowns = new HashMap<>();
    private final Map<UUID, Session> sessions = new HashMap<>();

    @Override public void onEnable() {
        saveDefaultConfig();
        pouchKey = new NamespacedKey(this, "thief_pouch");
        Bukkit.getPluginManager().registerEvents(this, this);
        Bukkit.getScheduler().runTaskTimer(this, this::tickSessions, 20L, 20L);
    }

    @Override public void onDisable() {
        for (UUID id : new ArrayList<>(sessions.keySet())) {
            Player p = Bukkit.getPlayer(id);
            if (p != null) p.closeInventory();
        }
        sessions.clear();
    }

    private String color(String s) { return ChatColor.translateAlternateColorCodes('&', s == null ? "" : s); }
    private void msg(Player p, String key) {
        String prefix = getConfig().getString("messages.prefix", "&8[&6Pouch&8] ");
        p.sendMessage(color(prefix + getConfig().getString("messages." + key, "&c" + key)));
    }
    private boolean allowed(Player p) {
        List<String> names = getConfig().getStringList("allowed-players");
        return names.isEmpty() || names.stream().anyMatch(n -> n.equalsIgnoreCase(p.getName()));
    }
    private long remaining(UUID id) { return cooldowns.getOrDefault(id, 0L) - System.currentTimeMillis(); }
    private boolean canStart(Player p) {
        if (!allowed(p)) { msg(p, "not-allowed"); return false; }
        if (!p.hasPermission("pickpocket.use")) { msg(p, "no-permission"); return false; }
        long left = remaining(p.getUniqueId());
        if (left > 0) {
            String text = getConfig().getString("messages.cooldown", "&cWait {seconds}s before using the pouch again.")
                    .replace("{seconds}", String.valueOf((left + 999) / 1000));
            p.sendMessage(color(getConfig().getString("messages.prefix", "&8[&6Pouch&8] ") + text));
            return false;
        }
        return true;
    }
    private boolean inRange(Player a, Player b) {
        if (a == null || b == null || !a.isOnline() || !b.isOnline() || !a.getWorld().equals(b.getWorld())) return false;
        double range = Math.max(0.0, getConfig().getDouble("range", 30.0));
        return a.getLocation().distanceSquared(b.getLocation()) <= range * range;
    }
    private boolean validTarget(Player thief, Player target) {
        return target != null && target.isOnline() && !target.equals(thief)
                && target.getGameMode() != org.bukkit.GameMode.SPECTATOR
                && !target.hasPermission("pickpocket.immune") && inRange(thief, target);
    }
    private boolean isPouch(ItemStack item) {
        if (item == null || item.getType() != Material.valueOf(getConfig().getString("pouch.material", "BLACK_BUNDLE"))) return false;
        ItemMeta meta = item.getItemMeta();
        return meta != null && meta.getPersistentDataContainer().has(pouchKey, PersistentDataType.BYTE);
    }
    private ItemStack createPouch() {
        Material material = Material.matchMaterial(getConfig().getString("pouch.material", "BLACK_BUNDLE"));
        if (material == null) material = Material.BUNDLE;
        ItemStack item = new ItemStack(material);
        ItemMeta meta = item.getItemMeta();
        meta.setDisplayName(color(getConfig().getString("pouch.name", "&6Thief's Pouch")));
        List<String> lore = getConfig().getStringList("pouch.lore").stream().map(this::color).toList();
        meta.setLore(lore);
        meta.getPersistentDataContainer().set(pouchKey, PersistentDataType.BYTE, (byte) 1);
        item.setItemMeta(meta);
        return item;
    }

    @EventHandler public void onUse(PlayerInteractEvent e) {
        if (e.getAction() != Action.RIGHT_CLICK_AIR && e.getAction() != Action.RIGHT_CLICK_BLOCK) return;
        Player p = e.getPlayer();
        if (!isPouch(p.getInventory().getItemInMainHand())) return;
        e.setCancelled(true);
        if (canStart(p)) openSelector(p);
    }
    @EventHandler public void onUseOnPlayer(PlayerInteractEntityEvent e) {
        if (e.getHand() != EquipmentSlot.HAND || !(e.getRightClicked() instanceof Player target)) return;
        Player thief = e.getPlayer();
        if (!isPouch(thief.getInventory().getItemInMainHand())) return;
        e.setCancelled(true);
        if (!canStart(thief)) return;
        if (!validTarget(thief, target)) { msg(thief, "invalid-target"); return; }
        startSession(thief, target);
    }

    private void openSelector(Player thief) {
        List<Player> targets = thief.getWorld().getPlayers().stream().filter(p -> validTarget(thief, p))
                .sorted(Comparator.comparingDouble(p -> p.getLocation().distanceSquared(thief.getLocation()))).toList();
        if (targets.isEmpty()) { msg(thief, "no-targets"); return; }
        SelectorHolder holder = new SelectorHolder();
        Inventory inv = Bukkit.createInventory(holder, 54, Component.text(color(getConfig().getString("gui.selector-title", "&8Choose a target"))));
        holder.inventory = inv;
        for (int i = 0; i < Math.min(45, targets.size()); i++) {
            Player target = targets.get(i);
            ItemStack head = new ItemStack(Material.PLAYER_HEAD);
            SkullMeta meta = (SkullMeta) head.getItemMeta();
            meta.setOwningPlayer((OfflinePlayer) target);
            meta.setDisplayName(color("&e" + target.getName()));
            meta.setLore(List.of(color("&7Distance: " + Math.round(thief.getLocation().distance(target.getLocation())) + " blocks"), color("&aClick to pickpocket")));
            head.setItemMeta(meta);
            inv.setItem(i, head);
            holder.targets.put(i, target.getUniqueId());
        }
        inv.setItem(49, named(Material.BARRIER, "&cClose"));
        thief.openInventory(inv);
    }

    private void startSession(Player thief, Player victim) {
        if (!canStart(thief) || !validTarget(thief, victim)) return;
        Session session = new Session(thief.getUniqueId(), victim.getUniqueId(),
                System.currentTimeMillis() + getConfig().getLong("session-seconds", 30) * 1000L);
        String title = getConfig().getString("gui.victim-title", "&8Pickpocketing {victim}").replace("{victim}", victim.getName());
        session.inventory = Bukkit.createInventory(new VictimHolder(session), 54, Component.text(color(title)));
        sessions.put(thief.getUniqueId(), session);
        refresh(session, victim);
        thief.openInventory(session.inventory);
    }
    private void refresh(Session s, Player victim) {
        Inventory inv = s.inventory;
        inv.clear();
        for (int i = 0; i < 36; i++) {
            ItemStack item = victim.getInventory().getItem(i);
            if (item != null) inv.setItem(i, item.clone());
        }
        for (int i = 36; i < 45; i++) inv.setItem(i, named(Material.GRAY_STAINED_GLASS_PANE, " "));
        inv.setItem(45, named(Material.PAPER, "&e" + victim.getName(), "&7Time remaining: " + Math.max(0, (s.expiresAt - System.currentTimeMillis()) / 1000) + "s"));
        if (getConfig().getBoolean("actions.scramble.enabled", true)) inv.setItem(48, named(Material.ENDER_PEARL, "&dScramble inventory"));
        if (getConfig().getBoolean("actions.force-drop.enabled", true)) inv.setItem(49, named(Material.DROPPER, "&cForce drop"));
        inv.setItem(50, named(Material.BARRIER, "&cClose"));
    }
    private ItemStack named(Material mat, String name, String... lore) {
        ItemStack item = new ItemStack(mat);
        ItemMeta meta = item.getItemMeta();
        meta.setDisplayName(color(name));
        if (lore.length > 0) meta.setLore(Arrays.stream(lore).map(this::color).toList());
        item.setItemMeta(meta);
        return item;
    }
    private boolean blacklisted(ItemStack item) {
        return item != null && getConfig().getStringList("blacklist").stream().anyMatch(s -> s.equalsIgnoreCase(item.getType().name()));
    }
    private void markUsed(Session s) {
        if (s.used) return;
        s.used = true;
        long seconds = Math.max(0, getConfig().getLong("cooldown-seconds", 10));
        cooldowns.put(s.thief, System.currentTimeMillis() + seconds * 1000L);
    }

    @EventHandler public void onInventoryClick(InventoryClickEvent e) {
        if (!(e.getWhoClicked() instanceof Player p)) return;
        Inventory top = e.getView().getTopInventory();
        if (top.getHolder() instanceof SelectorHolder holder) {
            e.setCancelled(true);
            if (e.getClickedInventory() != top) return;
            UUID targetId = holder.targets.get(e.getSlot());
            if (targetId == null) { if (e.getSlot() == 49) p.closeInventory(); return; }
            Player target = Bukkit.getPlayer(targetId);
            if (!canStart(p)) { p.closeInventory(); return; }
            if (!validTarget(p, target)) { msg(p, "invalid-target"); p.closeInventory(); return; }
            startSession(p, target);
            return;
        }
        if (!(top.getHolder() instanceof VictimHolder vh)) return;
        e.setCancelled(true);
        Session s = vh.session;
        if (!s.thief.equals(p.getUniqueId()) || sessions.get(p.getUniqueId()) != s) return;
        if (e.getClickedInventory() != top) return;
        Player victim = Bukkit.getPlayer(s.victim);
        if (victim == null) { endSession(p, "victim-left"); return; }
        if (!inRange(p, victim)) { endSession(p, "too-far"); return; }
        int slot = e.getSlot();
        if (slot == 50) { endSession(p, null); return; }
        if (slot >= 0 && slot < 36) steal(p, victim, s, slot);
        else if (slot == 48) scramble(p, victim, s);
        else if (slot == 49) forceDrop(p, victim, s);
    }

    private void steal(Player thief, Player victim, Session s, int slot) {
        ItemStack source = victim.getInventory().getItem(slot);
        if (source == null || source.getType().isAir() || blacklisted(source)) { msg(thief, "cannot-steal"); return; }
        int max = getConfig().getInt("max-steal-amount", 8);
        int amount = max <= 0 ? source.getAmount() : Math.min(max, source.getAmount());
        ItemStack taken = source.clone(); taken.setAmount(amount);
        Map<Integer, ItemStack> overflow = thief.getInventory().addItem(taken);
        int added = amount - overflow.values().stream().mapToInt(ItemStack::getAmount).sum();
        if (added <= 0) { thief.sendMessage(color("&cYour inventory is full.")); return; }
        source.setAmount(source.getAmount() - added);
        if (source.getAmount() <= 0) victim.getInventory().setItem(slot, null); else victim.getInventory().setItem(slot, source);
        markUsed(s);
        refresh(s, victim);
        thief.sendMessage(color("&aYou stole &e" + added + "x " + source.getType().name() + "&a!"));
    }
    private void scramble(Player thief, Player victim, Session s) {
        if (!thief.hasPermission("pickpocket.scramble")) { msg(thief, "no-permission"); return; }
        List<ItemStack> contents = new ArrayList<>();
        for (int i = 0; i < 36; i++) { ItemStack it = victim.getInventory().getItem(i); if (it != null && !it.getType().isAir()) contents.add(it.clone()); }
        if (contents.size() < 2) return;
        Collections.shuffle(contents);
        for (int i = 0; i < 36; i++) victim.getInventory().setItem(i, null);
        for (ItemStack it : contents) {
            int slot; do { slot = new Random().nextInt(36); } while (victim.getInventory().getItem(slot) != null);
            victim.getInventory().setItem(slot, it);
        }
        markUsed(s); refresh(s, victim); msg(thief, "scrambled"); msg(victim, "victim-scrambled");
    }
    private void forceDrop(Player thief, Player victim, Session s) {
        if (!thief.hasPermission("pickpocket.forcedrop")) { msg(thief, "no-permission"); return; }
        int stacks = Math.max(0, getConfig().getInt("actions.force-drop.stacks", 3));
        List<Integer> available = new ArrayList<>();
        for (int i = 0; i < 36; i++) { ItemStack it = victim.getInventory().getItem(i); if (it != null && !it.getType().isAir() && !blacklisted(it)) available.add(i); }
        if (available.isEmpty() || stacks == 0) return;
        Collections.shuffle(available);
        int count = Math.min(stacks, available.size());
        for (int i = 0; i < count; i++) {
            int slot = available.get(i); ItemStack it = victim.getInventory().getItem(slot);
            victim.getWorld().dropItemNaturally(victim.getLocation(), it.clone()); victim.getInventory().setItem(slot, null);
        }
        markUsed(s); refresh(s, victim); msg(thief, "dropped"); msg(victim, "victim-dropped");
    }
    private void endSession(Player p, String message) {
        sessions.remove(p.getUniqueId());
        if (message != null) msg(p, message);
        p.closeInventory();
    }
    private void tickSessions() {
        for (Session s : new ArrayList<>(sessions.values())) {
            Player thief = Bukkit.getPlayer(s.thief), victim = Bukkit.getPlayer(s.victim);
            if (thief == null) { sessions.remove(s.thief); continue; }
            if (victim == null) { endSession(thief, "victim-left"); continue; }
            if (!inRange(thief, victim)) { endSession(thief, "too-far"); continue; }
            if (System.currentTimeMillis() >= s.expiresAt) { endSession(thief, "time-up"); continue; }
            if (thief.getOpenInventory().getTopInventory().equals(s.inventory)) refresh(s, victim);
        }
    }
    @EventHandler public void onClose(InventoryCloseEvent e) {
        if (!(e.getPlayer() instanceof Player p)) return;
        if (e.getInventory().getHolder() instanceof VictimHolder vh && sessions.get(p.getUniqueId()) == vh.session)
            sessions.remove(p.getUniqueId());
    }
    @EventHandler public void onQuit(PlayerQuitEvent e) {
        sessions.remove(e.getPlayer().getUniqueId());
        sessions.entrySet().removeIf(entry -> entry.getValue().victim.equals(e.getPlayer().getUniqueId()));
    }

    @Override public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        if (!command.getName().equalsIgnoreCase("pouch")) return false;
        if (!sender.hasPermission("pickpocket.give")) { sender.sendMessage(color("&cYou don't have permission.")); return true; }
        if (args.length == 1 && args[0].equalsIgnoreCase("reload")) {
            reloadConfig(); sender.sendMessage(color("&aPickpocketPouch configuration reloaded.")); return true;
        }
        if (args.length >= 1 && args[0].equalsIgnoreCase("give")) {
            Player target;
            if (args.length >= 2) target = Bukkit.getPlayerExact(args[1]);
            else target = sender instanceof Player p ? p : null;
            if (target == null) { sender.sendMessage(color("&cPlayer not found (or specify a player from console).")); return true; }
            target.getInventory().addItem(createPouch());
            sender.sendMessage(color("&aGave a Thief's Pouch to " + target.getName() + ".")); return true;
        }
        sender.sendMessage(color("&eUsage: /pouch give [player] | /pouch reload"));
        return true;
    }

    private static final class SelectorHolder implements InventoryHolder {
        Inventory inventory; final Map<Integer, UUID> targets = new HashMap<>();
        @Override public Inventory getInventory() { return inventory; }
    }
    private static final class VictimHolder implements InventoryHolder {
        final Session session; VictimHolder(Session s) { session = s; }
        @Override public Inventory getInventory() { return session.inventory; }
    }
    private static final class Session {
        final UUID thief, victim; final long expiresAt; Inventory inventory; boolean used;
        Session(UUID thief, UUID victim, long expiresAt) { this.thief = thief; this.victim = victim; this.expiresAt = expiresAt; }
    }
}
