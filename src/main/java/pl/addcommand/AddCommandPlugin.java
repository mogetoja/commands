package pl.addcommand;

import io.papermc.paper.event.player.AsyncChatEvent;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextDecoration;
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryDragEvent;
import org.bukkit.event.player.PlayerCommandPreprocessEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryHolder;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.plugin.java.JavaPlugin;
import org.jetbrains.annotations.NotNull;

import java.util.*;
import java.util.concurrent.ConcurrentHashMap;

public class AddCommandPlugin extends JavaPlugin implements Listener {

    private static final String ADMIN = "addcommand.admin";

    private static class Draft {
        String name;
        String action;
        boolean console;
        boolean everyone; // domyslnie ukryta przed graczami bez permisji
    }

    private enum Input { NAME, ACTION }

    private static class Menu implements InventoryHolder {
        final boolean list;
        final List<String> names = new ArrayList<>();
        Inventory inventory;

        Menu(boolean list) { this.list = list; }

        @Override
        public @NotNull Inventory getInventory() { return inventory; }
    }

    private final Map<String, Draft> saved = new LinkedHashMap<>();
    private final Map<String, Command> registered = new HashMap<>();
    private final Map<UUID, Draft> drafts = new HashMap<>();
    private final Map<UUID, Input> waiting = new ConcurrentHashMap<>();
    private int depth = 0;

    @Override
    public void onEnable() {
        saveDefaultConfig();
        Bukkit.getPluginManager().registerEvents(this, this);
        ConfigurationSection section = getConfig().getConfigurationSection("commands");
        if (section == null) return;
        for (String name : section.getKeys(false)) {
            Draft d = new Draft();
            d.name = name;
            d.action = section.getString(name + ".action");
            d.console = section.getBoolean(name + ".console");
            d.everyone = section.getBoolean(name + ".everyone");
            if (d.action == null) continue;
            saved.put(name, d);
        }
        // po starcie serwera, zeby nie nadpisac komend innych pluginow
        Bukkit.getScheduler().runTask(this, () -> saved.values().forEach(this::register));
    }

    @Override
    public void onDisable() {
        new ArrayList<>(registered.keySet()).forEach(this::unregister);
    }

    @Override
    public boolean onCommand(@NotNull CommandSender sender, @NotNull Command command,
                             @NotNull String label, String[] args) {
        if (command.getName().equals("delcommand")) {
            if (args.length != 1) return false;
            String name = args[0].replaceFirst("^/", "").toLowerCase(Locale.ROOT);
            if (!saved.containsKey(name)) {
                sender.sendMessage(Component.text("Nie ma takiej komendy: /" + name, NamedTextColor.RED));
                return true;
            }
            delete(name);
            sender.sendMessage(Component.text("Usunieto komende /" + name, NamedTextColor.GREEN));
            return true;
        }
        if (!(sender instanceof Player player)) {
            sender.sendMessage("Ta komenda dziala tylko w grze.");
            return true;
        }
        openEditor(player);
        return true;
    }

    private boolean register(Draft d) {
        if (Bukkit.getCommandMap().getCommand(d.name) != null) {
            getLogger().warning("Komenda /" + d.name + " juz istnieje, pomijam.");
            return false;
        }
        Command cmd = new Command(d.name) {
            @Override
            public boolean execute(@NotNull CommandSender sender, @NotNull String label, String[] args) {
                run(sender, d, args);
                return true;
            }
        };
        // bez permisji komenda nie pokazuje sie pod Tabem i nie dziala
        if (!d.everyone) cmd.setPermission("addcommand.use." + d.name);
        Bukkit.getCommandMap().register("addcommand", cmd);
        registered.put(d.name, cmd);
        Bukkit.getOnlinePlayers().forEach(Player::updateCommands);
        return true;
    }

    private void unregister(String name) {
        Command cmd = registered.remove(name);
        if (cmd == null) return;
        Map<String, Command> known = Bukkit.getCommandMap().getKnownCommands();
        known.remove(name, cmd);
        known.remove("addcommand:" + name, cmd);
        cmd.unregister(Bukkit.getCommandMap());
        Bukkit.getOnlinePlayers().forEach(Player::updateCommands);
    }

    private void run(CommandSender sender, Draft d, String[] args) {
        if (depth >= 5) {
            sender.sendMessage(Component.text("Zapetlona komenda!", NamedTextColor.RED));
            return;
        }
        // {args} tylko dla komend gracza, zeby gracz nie wstrzykiwal nic do konsoli
        String line = d.action.replace("{player}", sender.getName())
                .replace("{args}", d.console ? "" : String.join(" ", args))
                .trim();
        depth++;
        try {
            for (String part : line.split(";")) {
                if (part.isBlank()) continue;
                Bukkit.dispatchCommand(d.console ? Bukkit.getConsoleSender() : sender, part.trim());
            }
        } finally {
            depth--;
        }
    }

    private ItemStack item(Material material, String name, String... lore) {
        ItemStack stack = new ItemStack(material);
        ItemMeta meta = stack.getItemMeta();
        meta.displayName(text(name, NamedTextColor.YELLOW));
        meta.lore(Arrays.stream(lore).map(l -> text(l, NamedTextColor.GRAY)).toList());
        stack.setItemMeta(meta);
        return stack;
    }

    private Component text(String s, NamedTextColor color) {
        return Component.text(s, color).decoration(TextDecoration.ITALIC, false);
    }

    private void openEditor(Player player) {
        Draft d = drafts.computeIfAbsent(player.getUniqueId(), id -> new Draft());
        Menu menu = new Menu(false);
        menu.inventory = Bukkit.createInventory(menu, 27, Component.text("Nowa komenda"));
        menu.inventory.setItem(4, item(d.everyone ? Material.LIME_DYE : Material.BARRIER,
                d.everyone ? "Widzi: WSZYSCY" : "Widzi: TYLKO Z PERMISJA",
                d.everyone ? "Kazdy gracz widzi ja pod Tabem"
                        : "addcommand.use." + (d.name == null ? "<nazwa>" : d.name) + " (OP ma domyslnie)",
                "Kliknij, aby zmienic"));
        menu.inventory.setItem(10, item(Material.NAME_TAG, "Nazwa komendy",
                d.name == null ? "nie ustawiono" : "/" + d.name));
        menu.inventory.setItem(12, item(Material.COMMAND_BLOCK, "Co ma robic",
                d.action == null ? "nie ustawiono" : "/" + d.action));
        menu.inventory.setItem(14, item(d.console ? Material.REDSTONE_BLOCK : Material.PLAYER_HEAD,
                d.console ? "Wykonuje: KONSOLA" : "Wykonuje: GRACZ",
                d.console ? "Uwaga: kazdy gracz uzyje jej z prawami konsoli" : "Z uprawnieniami gracza",
                "Kliknij, aby zmienic"));
        menu.inventory.setItem(16, item(Material.LIME_CONCRETE, "Zapisz"));
        menu.inventory.setItem(22, item(Material.BOOK, "Lista komend"));
        player.openInventory(menu.inventory);
    }

    private void openList(Player player) {
        Menu menu = new Menu(true);
        menu.inventory = Bukkit.createInventory(menu, 54, Component.text("Twoje komendy"));
        for (Draft d : saved.values()) {
            if (menu.names.size() >= 53) break;
            menu.inventory.setItem(menu.names.size(), item(Material.PAPER, "/" + d.name,
                    "/" + d.action, d.console ? "konsola" : "gracz",
                    d.everyone ? "widza wszyscy" : "tylko z permisja", "Shift + klik = usun"));
            menu.names.add(d.name);
        }
        menu.inventory.setItem(53, item(Material.ARROW, "Wroc"));
        player.openInventory(menu.inventory);
    }

    @Override
    public List<String> onTabComplete(@NotNull CommandSender sender, @NotNull Command command,
                                      @NotNull String label, String[] args) {
        if (!command.getName().equals("delcommand") || args.length != 1) return List.of();
        return saved.keySet().stream()
                .filter(n -> n.startsWith(args[0].toLowerCase(Locale.ROOT)))
                .toList();
    }

    @EventHandler
    public void onClick(InventoryClickEvent e) {
        if (!(e.getInventory().getHolder() instanceof Menu menu)) return;
        e.setCancelled(true);
        if (!(e.getWhoClicked() instanceof Player p) || !p.hasPermission(ADMIN)) return;
        if (e.getClickedInventory() != e.getInventory()) return;
        int slot = e.getSlot();
        boolean shift = e.isShiftClick();
        // otwieranie i zamykanie GUI dopiero w nastepnym ticku
        Bukkit.getScheduler().runTask(this, () -> {
            if (menu.list) {
                if (slot == 53) openEditor(p);
                else if (shift && slot < menu.names.size()) {
                    delete(menu.names.get(slot));
                    openList(p);
                }
                return;
            }
            Draft d = drafts.computeIfAbsent(p.getUniqueId(), id -> new Draft());
            switch (slot) {
                case 4 -> { d.everyone = !d.everyone; openEditor(p); }
                case 10 -> ask(p, Input.NAME, "Wpisz na czacie nazwe komendy, np. dzien");
                case 12 -> ask(p, Input.ACTION, "Wpisz komende do wykonania, np. time set day");
                case 14 -> { d.console = !d.console; openEditor(p); }
                case 16 -> save(p, d);
                case 22 -> openList(p);
                default -> { }
            }
        });
    }

    @EventHandler
    public void onDrag(InventoryDragEvent e) {
        if (e.getInventory().getHolder() instanceof Menu) e.setCancelled(true);
    }

    private void ask(Player p, Input input, String message) {
        waiting.put(p.getUniqueId(), input);
        p.closeInventory();
        p.sendMessage(Component.text(message + " (lub: anuluj)", NamedTextColor.AQUA));
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onChat(AsyncChatEvent e) {
        Player p = e.getPlayer();
        Input input = waiting.remove(p.getUniqueId());
        if (input == null) return;
        e.setCancelled(true);
        String msg = PlainTextComponentSerializer.plainText().serialize(e.message());
        Bukkit.getScheduler().runTask(this, () -> accept(p, input, msg));
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onTypedCommand(PlayerCommandPreprocessEvent e) {
        Input input = waiting.remove(e.getPlayer().getUniqueId());
        if (input == null) return;
        e.setCancelled(true);
        accept(e.getPlayer(), input, e.getMessage());
    }

    private void accept(Player p, Input input, String msg) {
        if (!p.hasPermission(ADMIN)) return;
        String value = msg.trim().replaceFirst("^/", "");
        Draft d = drafts.computeIfAbsent(p.getUniqueId(), id -> new Draft());
        if (!value.equalsIgnoreCase("anuluj") && !value.isEmpty()) {
            if (input == Input.ACTION) {
                d.action = value;
            } else if (value.toLowerCase(Locale.ROOT).matches("[a-z0-9_-]{1,32}")) {
                d.name = value.toLowerCase(Locale.ROOT);
            } else {
                p.sendMessage(Component.text("Nazwa: tylko a-z, 0-9, _ i -, bez spacji.", NamedTextColor.RED));
            }
        }
        openEditor(p);
    }

    private void save(Player p, Draft d) {
        if (d.name == null || d.action == null) {
            p.sendMessage(Component.text("Ustaw nazwe i dzialanie komendy.", NamedTextColor.RED));
            return;
        }
        if (!register(d)) {
            p.sendMessage(Component.text("Taka komenda juz istnieje.", NamedTextColor.RED));
            return;
        }
        saved.put(d.name, d);
        getConfig().set("commands." + d.name + ".action", d.action);
        getConfig().set("commands." + d.name + ".console", d.console);
        getConfig().set("commands." + d.name + ".everyone", d.everyone);
        saveConfig();
        drafts.remove(p.getUniqueId());
        p.closeInventory();
        p.sendMessage(Component.text("Dodano komende /" + d.name, NamedTextColor.GREEN));
    }

    private void delete(String name) {
        unregister(name);
        saved.remove(name);
        getConfig().set("commands." + name, null);
        saveConfig();
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent e) {
        waiting.remove(e.getPlayer().getUniqueId());
        drafts.remove(e.getPlayer().getUniqueId());
    }
}
