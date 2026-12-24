package de.ryze;

import org.bukkit.*;
import org.bukkit.block.Block;
import org.bukkit.block.BlockFace;
import org.bukkit.block.TileState;
import org.bukkit.block.data.type.Leaves;
import org.bukkit.command.*;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.enchantments.Enchantment;
import org.bukkit.entity.Player;
import org.bukkit.event.*;
import org.bukkit.event.block.BlockBreakEvent;
import org.bukkit.event.inventory.*;
import org.bukkit.inventory.*;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.plugin.java.JavaPlugin;

import java.io.File;
import java.io.IOException;
import java.util.*;

public class RyzeShards extends JavaPlugin implements Listener, java.util.function.ToLongFunction<UUID> {
    private YamlConfiguration data;
    private NamespacedKey key;
    private final Set<UUID> busy = new HashSet<>();

    private enum Tool {
        PICKAXE(Material.NETHERITE_PICKAXE, "§d§lRyze Spitzhacke", "§7Baut 3x3 ab", 13),
        AXT(Material.NETHERITE_AXE, "§d§lRyze Baumfäller", "§7Fällt den ganzen Baum", 11),
        SCHAUFEL(Material.NETHERITE_SHOVEL, "§d§lRyze Schaufel", "§7Gräbt 3x3", 15);

        final Material material;
        final String name, info;
        final int slot;
        Tool(Material material, String name, String info, int slot) {
            this.material = material; this.name = name; this.info = info; this.slot = slot;
        }
    }

    private static final class Menu implements InventoryHolder {
        Inventory inv;
        @Override public Inventory getInventory() { return inv; }
    }

    @Override
    public void onEnable() {
        saveDefaultConfig();
        data = YamlConfiguration.loadConfiguration(new File(getDataFolder(), "data.yml"));
        key = new NamespacedKey(this, "tool");
        getServer().getPluginManager().registerEvents(this, this);
        getServer().getScheduler().runTaskTimer(this, this::minute, 1200, 1200);
    }

    // ---------- Shards ----------
    /** Fuer andere Plugins (Scoreboard): Ryze eines Spielers. */
    @Override
    public long applyAsLong(UUID id) { return shards(id); }

    private long shards(UUID id) { return data.getLong("shards." + id); }

    private void set(UUID id, long v) {
        data.set("shards." + id, Math.max(0, v));
        save();
    }

    private void save() {
        try { data.save(new File(getDataFolder(), "data.yml")); }
        catch (IOException e) { getLogger().severe("data.yml nicht gespeichert: " + e); }
    }

    private void minute() {
        for (Player p : Bukkit.getOnlinePlayers()) {
            String path = "minuten." + p.getUniqueId();
            int m = data.getInt(path) + 1;
            if (m >= getConfig().getInt("minuten", 10)) {
                m = 0;
                long reward = getConfig().getLong("ryze-pro-belohnung", 5);
                data.set("shards." + p.getUniqueId(), shards(p.getUniqueId()) + reward);
                p.sendMessage("§d+" + reward + " Ryze §7fürs Spielen!");
            }
            data.set(path, m);
        }
        save();
    }

    @Override
    public boolean onCommand(CommandSender sender, Command cmd, String label, String[] a) {
        if (cmd.getName().equals("shards") && a.length == 3 && sender.hasPermission("ryze.shards.admin")) {
            Player t = Bukkit.getPlayerExact(a[1]);
            long v;
            try { v = Long.parseLong(a[2]); } catch (NumberFormatException e) { return false; }
            if (t == null || v < 0 || v > 1_000_000_000L) return false;
            long now = shards(t.getUniqueId());
            switch (a[0].toLowerCase(Locale.ROOT)) {
                case "give" -> set(t.getUniqueId(), now + v);
                case "take" -> set(t.getUniqueId(), now - v);
                case "set" -> set(t.getUniqueId(), v);
                default -> { return false; }
            }
            sender.sendMessage("§a" + t.getName() + " hat jetzt " + shards(t.getUniqueId()) + " Ryze.");
            return true;
        }
        if (!(sender instanceof Player p)) return true;
        if (cmd.getName().equals("shards")) p.sendMessage("§7Du hast §d" + shards(p.getUniqueId()) + " Ryze");
        else shop(p);
        return true;
    }

    // ---------- Shop ----------
    private long price(Tool t) { return Math.max(1, getConfig().getLong("preise." + t.name().toLowerCase(Locale.ROOT), 500)); }

    private ItemStack item(Tool t) {
        ItemStack s = new ItemStack(t.material);
        ItemMeta meta = s.getItemMeta();
        meta.setDisplayName(t.name);
        meta.setLore(List.of(t.info, "§8Beim Schleichen nur 1 Block"));
        meta.addEnchant(Enchantment.EFFICIENCY, 5, true);
        meta.addEnchant(Enchantment.UNBREAKING, 3, true);
        meta.getPersistentDataContainer().set(key, PersistentDataType.STRING, t.name());
        s.setItemMeta(meta);
        return s;
    }

    private void shop(Player p) {
        Menu m = new Menu();
        m.inv = Bukkit.createInventory(m, 27, "§5§lRyze Shop §8| §d" + shards(p.getUniqueId()) + " Ryze");
        for (Tool t : Tool.values()) {
            ItemStack s = item(t);
            ItemMeta meta = s.getItemMeta();
            meta.setLore(List.of(t.info, "§7Preis: §d" + price(t) + " Ryze", "§eKlick zum Kaufen"));
            s.setItemMeta(meta);
            m.inv.setItem(t.slot, s);
        }
        p.openInventory(m.inv);
    }

    @EventHandler
    public void click(InventoryClickEvent e) {
        if (!(e.getView().getTopInventory().getHolder() instanceof Menu)) return;
        e.setCancelled(true);
        if (e.getClick() == ClickType.DOUBLE_CLICK) return;
        Player p = (Player) e.getWhoClicked();
        for (Tool t : Tool.values()) {
            if (e.getRawSlot() != t.slot) continue;
            if (shards(p.getUniqueId()) < price(t)) p.sendMessage("§cDu hast nicht genug Ryze!");
            else if (p.getInventory().firstEmpty() < 0) p.sendMessage("§cDein Inventar ist voll.");
            else {
                set(p.getUniqueId(), shards(p.getUniqueId()) - price(t));
                p.getInventory().addItem(item(t));
                p.sendMessage("§aGekauft: " + t.name);
            }
        }
    }

    @EventHandler
    public void drag(InventoryDragEvent e) {
        if (e.getView().getTopInventory().getHolder() instanceof Menu) e.setCancelled(true);
    }

    // ---------- Tools ----------
    private String tool(ItemStack s) {
        return s == null || !s.hasItemMeta() ? null
                : s.getItemMeta().getPersistentDataContainer().get(key, PersistentDataType.STRING);
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onBreak(BlockBreakEvent e) {
        Player p = e.getPlayer();
        String type = tool(p.getInventory().getItemInMainHand());
        if (type == null || p.isSneaking() || busy.contains(p.getUniqueId())) return;
        Block start = e.getBlock();
        List<Block> blocks = type.equals("AXT") ? tree(start) : square(p, start);
        if (blocks.isEmpty()) return;
        // einen Tick spaeter, player.breakBlock beachtet Schutz, Drops und Haltbarkeit
        getServer().getScheduler().runTask(this, () -> {
            busy.add(p.getUniqueId());
            try {
                for (Block b : blocks) {
                    if (!type.equals(tool(p.getInventory().getItemInMainHand()))) break;
                    p.breakBlock(b);
                }
            } finally { busy.remove(p.getUniqueId()); }
        });
    }

    private List<Block> square(Player p, Block c) {
        List<Block> out = new ArrayList<>();
        // nicht isPreferredTool: das ist auch bei Brettern, Glas, Wolle usw. true
        Tag<Material> mineable = p.getInventory().getItemInMainHand().getType() == Material.NETHERITE_SHOVEL
                ? Tag.MINEABLE_SHOVEL : Tag.MINEABLE_PICKAXE;
        if (!mineable.isTagged(c.getType())) return out;
        BlockFace face = p.getTargetBlockFace(6);
        if (face == null) return out;
        for (int a = -1; a <= 1; a++)
            for (int b = -1; b <= 1; b++) {
                if (a == 0 && b == 0) continue;
                Block n = face.getModY() != 0 ? c.getRelative(a, 0, b)
                        : face.getModX() != 0 ? c.getRelative(0, a, b) : c.getRelative(a, b, 0);
                if (!n.isEmpty() && !n.isLiquid() && n.getType().getHardness() >= 0
                        && mineable.isTagged(n.getType()) && !(n.getState() instanceof TileState)) out.add(n);
            }
        return out;
    }

    /** Alle verbundenen Staemme, nur wenn natuerliche Blaetter dran sind (schuetzt Holzhaeuser). */
    private List<Block> tree(Block start) {
        if (!Tag.LOGS.isTagged(start.getType())) return List.of();
        Material log = start.getType();
        Set<Block> seen = new LinkedHashSet<>();
        Deque<Block> todo = new ArrayDeque<>(List.of(start));
        seen.add(start);
        boolean leaves = false;
        while (!todo.isEmpty() && seen.size() < 150) {
            Block b = todo.poll();
            for (int x = -1; x <= 1; x++)
                for (int y = 0; y <= 1; y++)
                    for (int z = -1; z <= 1; z++) {
                        Block n = b.getRelative(x, y, z);
                        if (n.getBlockData() instanceof Leaves l && !l.isPersistent()) leaves = true;
                        if (n.getType() == log && seen.add(n)) todo.add(n);
                    }
        }
        if (!leaves) return List.of();
        seen.remove(start);
        return new ArrayList<>(seen);
    }
}
