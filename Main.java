import javax.print.*;
import javax.swing.*;
import javax.swing.event.ChangeEvent;
import javax.swing.event.ChangeListener;
import javax.swing.event.ListSelectionEvent;
import javax.swing.event.ListSelectionListener;
import javax.swing.border.TitledBorder;
import javax.swing.table.DefaultTableModel;
import java.awt.*;
import java.awt.event.ActionEvent;
import java.awt.event.ActionListener;
import java.awt.event.ComponentAdapter;
import java.awt.event.ComponentEvent;
import java.awt.event.WindowAdapter;
import java.awt.event.WindowEvent;
import java.io.*;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.nio.charset.Charset;
import java.nio.file.*;
import java.text.SimpleDateFormat;
import java.security.MessageDigest;
import java.util.*;
import java.util.List;

/**
 * Gerenciador de Comandas - Java Swing (compatível com Java 7 ou superior)
 * Compilar: javac -encoding UTF-8 Main.java
 * Executar: java Main
 */
public class Main {

    // ===================== MODELO / DADOS =====================
    static class User implements Serializable {
        private static final long serialVersionUID = 1L;
        String name, hash; boolean admin;
        User(String n, String pass, boolean a) { name = n; hash = hash(pass); admin = a; }
    }

    static class Product implements Serializable {
        private static final long serialVersionUID = 1L;
        String name; BigDecimal price; String category;
        Product(String n, BigDecimal p, String c) { name = n; price = p; category = c; }
    }

    static class Item implements Serializable {
        private static final long serialVersionUID = 1L;
        String name; BigDecimal price; int qty; String obs;
        boolean food, acomp;            // food = prato da sub-aba Comida; acomp = Acompanhamento extra (depende de um prato de Comida)
        String opt; BigDecimal extra;   // opção (ex.: suco "Com leite") e acréscimo por unidade (já somado em price)
        Item(String n, BigDecimal p, int q, String o) { name = n; price = p; qty = q; obs = o; }
        Item(String n, BigDecimal p, int q, String o, String opt, BigDecimal extra) {
            this(n, p, q, o); this.opt = opt; this.extra = extra;
        }
        BigDecimal total() { return price.multiply(BigDecimal.valueOf(qty)); }
        /** Valor unitário cadastrado no produto (sem o acréscimo do extra, ex.: leite). */
        BigDecimal unitBase() { return (extra != null && extra.signum() > 0) ? price.subtract(extra) : price; }
    }

    static class Sale implements Serializable {
        private static final long serialVersionUID = 1L;
        int orderNo; Date when; String payment; BigDecimal total; String user;
        String ref; BigDecimal paid, change; List<Item> items;   // detalhes para reimpressão
        Sale(int o, Date w, String p, BigDecimal t, String u) { orderNo = o; when = w; payment = p; total = t; user = u; }
    }

    /** Registro de acesso (login/logout) de um usuário. */
    static class Access implements Serializable {
        private static final long serialVersionUID = 1L;
        String user; Date in, out;      // out == null enquanto a sessão estiver aberta
        Access(String u, Date i) { user = u; in = i; }
    }

    static class Data implements Serializable {
        private static final long serialVersionUID = 1L;
        String estName = "", estAddress = "";
        List<User> users = new ArrayList<>();
        List<Product> products = new ArrayList<>();
        List<Product> extras = new ArrayList<>();   // Comida > Acompanhamento extra (porções extras)
        int nextOrder = 1;              // não usado mais (mantido por compatibilidade)
        String lastPrinter = null;      // impressora escolhida manualmente
        boolean manualPrinter = false;
        List<Sale> sales = new ArrayList<>();
        List<Access> accesses = new ArrayList<>();   // histórico de acessos (visível só para ADM)
        List<String> categories = new ArrayList<>(Arrays.asList(DEFAULT_CATS));
        int ver = 3;                    // versão dos dados (2 = Refrigerantes/Cafés/Almoços/Sucos; 3 = + Confeitos/Brebotos)
        int cutMode = 0;                // corte do papel: 0 total, 1 parcial, 2 avançar+cortar, 3 ESC m, 4 sem corte
    }

    static final String[] DEFAULT_CATS = {"Comida", "Sopas", "Salgados", "Refrigerantes", "Sobremesas", "Cafés", "Almoços", "Sucos", "Confeitos", "Brebotos"};
    static final String[] CUT_NAMES = {"Corte total", "Corte parcial", "Avançar e cortar", "Corte ESC m", "Sem corte"};
    static final String[] JUICE_OPTS = {"Com açúcar", "Sem açúcar", "Com leite"};
    static final BigDecimal MILK_EXTRA = new BigDecimal("1.00");

    static Data data = new Data();
    static Access currentAccess = null;   // sessão aberta neste momento

    /** Registra a entrada do usuário no histórico de acessos. */
    static void openAccess(User u) {
        currentAccess = new Access(u.name, new Date());
        data.accesses.add(currentAccess);
        save();
    }

    /** Registra a saída (Sair ou fechar a janela). */
    static void closeAccess() {
        if (currentAccess != null && currentAccess.out == null) { currentAccess.out = new Date(); save(); }
        currentAccess = null;
    }

    static String dur(long ms) {
        if (ms < 0) ms = 0;
        long s = ms / 1000;
        return String.format("%02d:%02d:%02d", s / 3600, (s % 3600) / 60, s % 60);
    }
    static final Path FILE = Paths.get(System.getProperty("user.home"), ".comanda", "dados.dat");
    static final Locale BR = Locale.forLanguageTag("pt-BR");

    static void load() {
        try (ObjectInputStream in = new ObjectInputStream(Files.newInputStream(FILE))) {
            data = (Data) in.readObject();
            if (data.sales == null) data.sales = new ArrayList<>();
            if (data.accesses == null) data.accesses = new ArrayList<>();
            if (data.extras == null) data.extras = new ArrayList<>();
            if (data.categories == null || data.categories.isEmpty())
                data.categories = new ArrayList<>(Arrays.asList(DEFAULT_CATS));
            if (data.ver < 3) migrate();
            if (data.cutMode < 0 || data.cutMode >= CUT_NAMES.length) data.cutMode = 0;
            for (Product p : data.products)
                if (p.category == null || !data.categories.contains(p.category)) p.category = data.categories.get(0);
        } catch (Exception e) {
            // arquivo existente mas ilegível (ex.: gerado por outra versão): guarda uma cópia antes de recomeçar
            try {
                if (Files.exists(FILE))
                    Files.copy(FILE, FILE.resolveSibling("dados_backup_" + System.currentTimeMillis() + ".dat"));
            } catch (Exception ignored) { }
            data = new Data();
        }
    }

    static boolean hasCat(String name) {
        for (String c : data.categories) if (c.equalsIgnoreCase(name)) return true;
        return false;
    }

    // Dados de versões antigas: Bebidas -> Refrigerantes e inclusão de Cafés, Almoços, Sucos, Confeitos e Brebotos
    static void migrate() {
        int i = data.categories.indexOf("Bebidas");
        if (i >= 0) {
            if (hasCat("Refrigerantes")) data.categories.remove(i);
            else data.categories.set(i, "Refrigerantes");
            if (data.products != null)
                for (Product p : data.products) if ("Bebidas".equals(p.category)) p.category = "Refrigerantes";
        }
        for (String c : new String[]{"Cafés", "Almoços", "Sucos", "Confeitos", "Brebotos"})
            if (!hasCat(c)) data.categories.add(c);
        data.ver = 3;
        save();
    }

    static void save() {
        try {
            Files.createDirectories(FILE.getParent());
            try (ObjectOutputStream out = new ObjectOutputStream(Files.newOutputStream(FILE))) { out.writeObject(data); }
        } catch (IOException e) { err(null, "Erro ao salvar dados: " + e.getMessage()); }
    }

    static String hash(String s) {
        try {
            byte[] d = MessageDigest.getInstance("SHA-256").digest(s.getBytes("UTF-8"));
            StringBuilder sb = new StringBuilder();
            for (byte b : d) sb.append(String.format("%02x", b));
            return sb.toString();
        } catch (Exception e) { throw new RuntimeException(e); }
    }

    // ===================== LAYOUT RESPONSIVO =====================
    /** Painel de fluxo que quebra em várias linhas quando a janela é estreita (nada fica sobreposto). */
    static class WrapPanel extends JPanel {
        WrapPanel(int align) { super(new FlowLayout(align, 6, 4)); }

        int availableWidth() {
            JRootPane rp = getRootPane();
            if (rp == null || rp.getWidth() <= 0) return 100000;
            int w = rp.getWidth() - 16;
            for (Container c = getParent(); c != null && c != rp; c = c.getParent()) {
                Insets in = c.getInsets();
                w -= in.left + in.right;
            }
            return w;
        }

        public Dimension getPreferredSize() {
            FlowLayout fl = (FlowLayout) getLayout();
            int hg = fl.getHgap(), vg = fl.getVgap();
            Insets in = getInsets();
            int maxW = availableWidth() - in.left - in.right - hg * 2;
            int x = 0, rowH = 0, h = 0, w = 0;
            for (Component c : getComponents()) {
                if (!c.isVisible()) continue;
                Dimension d = c.getPreferredSize();
                if (x > 0 && x + d.width > maxW) { w = Math.max(w, x - hg); h += rowH + vg; x = 0; rowH = 0; }
                x += d.width + hg; rowH = Math.max(rowH, d.height);
            }
            w = Math.max(w, x - hg); h += rowH;
            return new Dimension(w + in.left + in.right + hg * 2, h + in.top + in.bottom + vg * 2);
        }

        public Dimension getMinimumSize() { return new Dimension(0, getPreferredSize().height); }
    }

    /** Painel que não guarda o tamanho preferido em cache (necessário para o WrapPanel reagir ao redimensionar). */
    static class NoCache extends JPanel {
        NoCache(LayoutManager l) { super(l); }
        public Dimension getPreferredSize() { return getLayout().preferredLayoutSize(this); }
    }

    /** Empilha componentes na vertical; cada linha usa só a altura de que precisa e ocupa toda a largura. */
    static class VPanel extends JPanel {
        int y = 0; final int gap;
        VPanel(int gap) { super(new GridBagLayout()); this.gap = gap; }
        public Component add(Component c) {
            GridBagConstraints g = new GridBagConstraints();
            g.gridx = 0; g.gridy = y++; g.weightx = 1; g.fill = GridBagConstraints.HORIZONTAL;
            g.insets = new Insets(0, 0, gap, 0);
            super.add(c, g);
            return c;
        }
    }

    static JPanel stack(JComponent a, JComponent b) {
        JPanel p = new NoCache(new BorderLayout());
        p.add(a, BorderLayout.NORTH); p.add(b, BorderLayout.CENTER);
        return p;
    }

    // ===================== ESCALA (botões e campos crescem/diminuem com a janela) =====================
    static final float REF_W = 1000f, REF_H = 680f, MIN_SCALE = 0.65f, MAX_SCALE = 1.8f;

    /** Aplica o fator de escala nas fontes (e, por consequência, no tamanho de botões, campos, abas e linhas de tabela). */
    static void applyScale(Component c, float s) {
        if (c instanceof JComponent) {
            JComponent jc = (JComponent) c;
            Font base = (Font) jc.getClientProperty("baseFont");
            if (base == null) { base = jc.getFont(); jc.putClientProperty("baseFont", base); }
            if (base != null) jc.setFont(base.deriveFont(Math.max(8f, base.getSize2D() * s)));
            if (jc.getBorder() instanceof TitledBorder) {
                TitledBorder tb = (TitledBorder) jc.getBorder();
                Font tf = (Font) jc.getClientProperty("baseTitleFont");
                if (tf == null) {
                    tf = tb.getTitleFont();
                    if (tf == null) tf = UIManager.getFont("TitledBorder.font");
                    if (tf == null) tf = base;
                    jc.putClientProperty("baseTitleFont", tf);
                }
                if (tf != null) tb.setTitleFont(tf.deriveFont(Math.max(8f, tf.getSize2D() * s)));
            }
            if (jc instanceof JTable) {
                JTable t = (JTable) jc;
                t.setRowHeight(t.getFontMetrics(t.getFont()).getHeight() + Math.round(6 * s));
            }
        }
        if (c instanceof Container)
            for (Component k : ((Container) c).getComponents()) applyScale(k, s);
    }

    // ===================== UTILITÁRIOS =====================
    static String rpt(String s, int n) {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < n; i++) sb.append(s);
        return sb.toString();
    }

    static boolean blank(String s) { return s == null || s.trim().isEmpty(); }

    static Date parseDate(SimpleDateFormat f, String s) throws Exception {
        s = s.trim();
        if (s.length() != 10) throw new Exception("formato");
        return f.parse(s);
    }

    static String money(BigDecimal v) {
        return "R$ " + v.setScale(2, RoundingMode.HALF_UP).toPlainString().replace('.', ',');
    }

    static BigDecimal parse(String s) {
        try {
            s = s.trim().replace("R$", "").replace(" ", "");
            if (s.contains(",")) s = s.replace(".", "").replace(",", ".");
            return new BigDecimal(s).setScale(2, RoundingMode.HALF_UP);
        } catch (Exception e) { return null; }
    }

    static void err(Component c, String m) { JOptionPane.showMessageDialog(c, m, "Atenção", JOptionPane.WARNING_MESSAGE); }
    static void info(Component c, String m) { JOptionPane.showMessageDialog(c, m, "Informação", JOptionPane.INFORMATION_MESSAGE); }

    static DefaultTableModel model(String... cols) {
        return new DefaultTableModel(cols, 0) { public boolean isCellEditable(int r, int c) { return false; } };
    }

    static JPanel row(String label, JComponent comp) {
        JPanel p = new JPanel(new BorderLayout(8, 0));
        JLabel l = new JLabel(label) {      // largura/altura acompanham o tamanho da fonte (redimensionamento)
            public Dimension getPreferredSize() {
                Dimension d = super.getPreferredSize();
                float k = getFont().getSize2D() / 12f;
                return new Dimension(Math.max(d.width, (int) (120 * k)), Math.max(d.height, (int) (24 * k)));
            }
        };
        p.add(l, BorderLayout.WEST); p.add(comp, BorderLayout.CENTER);
        return p;
    }

    // ===================== CUPOM / IMPRESSÃO =====================
    static String pad(String left, String right, int w) {
        int space = w - left.length() - right.length();
        if (space < 1) { left = left.substring(0, Math.max(0, w - right.length() - 1)); space = 1; }
        return left + rpt(" ", space) + right;
    }

    static String center(String s, int w) {
        if (s.length() >= w) return s;
        return rpt(" ", (w - s.length()) / 2) + s;
    }

    static List<String> wrap(String s, int w) {
        List<String> out = new ArrayList<>();
        while (s.length() > w) { out.add(s.substring(0, w)); s = s.substring(w); }
        out.add(s);
        return out;
    }

    static String[] optParts(String opt) { return opt.split(" \\+ "); }

    static String buildReceipt(List<Item> items, String ref, String payment,
                               BigDecimal total, BigDecimal paid, BigDecimal change, int w, Date when,
                               boolean copy, String attendant) {
        StringBuilder sb = new StringBuilder();
        String line = rpt("-", w);
        for (String s : wrap(data.estName.toUpperCase(), w)) sb.append(center(s, w)).append('\n');
        for (String s : wrap(data.estAddress, w)) sb.append(center(s, w)).append('\n');
        sb.append(line).append('\n');
        if (!blank(ref)) sb.append(center("Cliente: " + ref, w)).append('\n');
        sb.append(center(new SimpleDateFormat("dd/MM/yyyy HH:mm:ss").format(when), w)).append('\n');
        if (copy) sb.append(center("*** 2a VIA - REIMPRESSAO ***", w)).append('\n');
        sb.append(line).append('\n');
        sb.append(pad("ITEM", "VALOR", w)).append('\n');
        sb.append(line).append('\n');
        for (Item it : items) {
            String l = it.qty + "x " + it.name;
            String r = money(it.total());
            String unit = "  (" + money(it.unitBase()) + " un.)";
            sb.append(pad(l, r, w)).append('\n');
            sb.append(unit).append('\n');
            if (it.opt != null)
                for (String part : optParts(it.opt)) {
                    BigDecimal ex = ("Com leite".equals(part) && it.extra != null) ? it.extra.multiply(BigDecimal.valueOf(it.qty)) : BigDecimal.ZERO;
                    sb.append(pad("  > " + part, ex.signum() > 0 ? "+" + money(ex) : "", w)).append('\n');
                }
            if (it.obs != null && !blank(it.obs))
                for (String s : wrap("  Obs: " + it.obs, w)) sb.append(s).append('\n');
        }
        sb.append(line).append('\n');
        sb.append(pad("TOTAL", money(total), w)).append('\n');
        sb.append(pad("Pagamento", payment, w)).append('\n');
        if (paid != null) {
            sb.append(pad("Valor pago", money(paid), w)).append('\n');
            sb.append(pad("Troco", money(change), w)).append('\n');
        }
        sb.append(line).append('\n');
        sb.append(center("Obrigado pela preferencia!", w)).append('\n');
        sb.append(center("*** Nao e documento fiscal ***", w)).append('\n');
        if (!blank(attendant))
            for (String x : wrap("Atendido Por: " + attendant, w)) sb.append(center(x, w)).append('\n');
        return sb.toString();
    }

    static void printThermal(String printerName, String text) throws Exception {
        PrintService target = null;
        for (PrintService ps : PrintServiceLookup.lookupPrintServices(null, null))
            if (ps.getName().equals(printerName)) { target = ps; break; }
        if (target == null) throw new Exception("Impressora não encontrada: " + printerName);

        Charset cs;
        try { cs = Charset.forName("Cp860"); } catch (Exception e) { cs = Charset.forName("ISO-8859-1"); }

        ByteArrayOutputStream bo = new ByteArrayOutputStream();
        bo.write(new byte[]{0x1B, 0x40});          // ESC @  inicializa
        bo.write(new byte[]{0x1B, 0x74, 0x03});    // ESC t 3 -> página de código PC860 (português)
        bo.write(text.getBytes(cs));
        bo.write(new byte[]{0x0A, 0x0A, 0x0A, 0x0A, 0x0A});   // avança o papel até a guilhotina
        switch (data.cutMode) {
            case 0: bo.write(new byte[]{0x1D, 0x56, 0x00}); break;          // GS V 0   -> corte total
            case 1: bo.write(new byte[]{0x1D, 0x56, 0x01}); break;          // GS V 1   -> corte parcial
            case 2: bo.write(new byte[]{0x1D, 0x56, 0x42, 0x00}); break;    // GS V B 0 -> avança e corta (parcial)
            case 3: bo.write(new byte[]{0x1B, 0x6D}); break;                // ESC m    -> corte (Bematech/Daruma/Elgin)
            default: break;                                                 // sem corte
        }

        DocPrintJob job = target.createPrintJob();
        Doc doc = new SimpleDoc(new ByteArrayInputStream(bo.toByteArray()), DocFlavor.INPUT_STREAM.AUTOSENSE, null);
        job.print(doc, null);
    }


    // ===================== DETECÇÃO DE IMPRESSORAS TÉRMICAS =====================
    static class PrinterInfo {
        String name, driver = "", port = ""; int score = 0;
        PrinterInfo(String n) { name = n; }
        boolean thermal() { return score >= 8; }
    }

    static final String[] THERMAL_KEYS = {
        "thermal", "termica", "térmica", "receipt", "recibo", "escpos", "esc/pos", "esc-pos", "pos-", "pos ", "pos80", "pos58",
        "tm-t", "tm-u", "tm-m", "epson tm", "tsp", "star ", "elgin", "bematech", "mp-4200", "mp-100", "mp-20", "daruma", "dr800",
        "tanca", "sweda", "gertec", "control id", "controlid", "print id", "i7 ", "i8 ", "i9 ", "xprinter", "xp-", "rongta", "zjiang",
        "jetway", "kp-", "nitere", "knup", "diebold", "argox", "citizen", "bixolon", "srp-", "80mm", "58mm", "80 mm", "58 mm",
        "text only", "somente texto", "apenas texto", "ticket", "cupom", "label"
    };
    static final String[] VIRTUAL_KEYS = {
        "pdf", "xps", "onenote", "fax", "anydesk", "snagit", "send to", "enviar para", "microsoft print", "cutepdf", "dopdf",
        "bullzip", "image writer", "document writer", "teamviewer", "virtual"
    };

    static List<PrinterInfo> detectPrinters() {
        Map<String, PrinterInfo> map = new LinkedHashMap<>();
        for (PrintService ps : PrintServiceLookup.lookupPrintServices(null, null)) map.put(ps.getName(), new PrinterInfo(ps.getName()));

        // No Windows, consulta driver e porta (USB/COM/LPT) de cada impressora
        if (System.getProperty("os.name", "").toLowerCase().contains("win") && !map.isEmpty()) {
            try {
                Process p = new ProcessBuilder("powershell", "-NoProfile", "-NonInteractive", "-Command",
                        "[Console]::OutputEncoding=[Text.Encoding]::UTF8; Get-WmiObject Win32_Printer | ForEach-Object { $_.Name + '|' + $_.DriverName + '|' + $_.PortName }")
                        .redirectErrorStream(true).start();
                try (BufferedReader br = new BufferedReader(new InputStreamReader(p.getInputStream(), "UTF-8"))) {
                    String line;
                    while ((line = br.readLine()) != null) {
                        String[] f = line.split("\\|", -1);
                        if (f.length >= 3 && map.containsKey(f[0])) { map.get(f[0]).driver = f[1]; map.get(f[0]).port = f[2]; }
                    }
                }
                p.destroy();
            } catch (Exception ignored) { /* segue só com os nomes */ }
        }

        for (PrinterInfo pi : map.values()) {
            String txt = (pi.name + " " + pi.driver).toLowerCase() + " ";
            String port = pi.port.toUpperCase();
            int sc = 0;
            for (String k : VIRTUAL_KEYS) if (txt.contains(k)) sc -= 100;
            if (port.startsWith("PORTPROMPT") || port.startsWith("FILE") || port.startsWith("NUL") || port.contains("XPS")) sc -= 100;
            for (String k : THERMAL_KEYS) if (txt.contains(k)) { sc += 10; break; }
            if (port.startsWith("USB") || port.startsWith("COM") || port.startsWith("LPT")) sc += 4;
            else if (port.startsWith("IP_") || port.startsWith("TCP") || port.startsWith("WSD")) sc += 1;
            pi.score = sc;
        }
        List<PrinterInfo> list = new ArrayList<>(map.values());
        Collections.sort(list, new Comparator<PrinterInfo>() {
            public int compare(PrinterInfo a, PrinterInfo b) { return Integer.compare(b.score, a.score); }
        });
        return list;
    }

    // ===================== CONFIGURAÇÃO INICIAL (1º ADM) =====================
    static boolean firstSetup() {
        JTextField est = new JTextField(), addr = new JTextField(), user = new JTextField();
        JPasswordField pass = new JPasswordField(), pass2 = new JPasswordField();
        JPanel p = new JPanel(new GridLayout(0, 1, 0, 6));
        p.setPreferredSize(new Dimension(420, 200));
        p.add(row("Estabelecimento:", est)); p.add(row("Endereço:", addr));
        p.add(row("Usuário ADM:", user)); p.add(row("Senha:", pass)); p.add(row("Confirmar senha:", pass2));
        while (true) {
            int r = JOptionPane.showConfirmDialog(null, p, "Primeiro acesso - Criar administrador",
                    JOptionPane.OK_CANCEL_OPTION, JOptionPane.PLAIN_MESSAGE);
            if (r != JOptionPane.OK_OPTION) return false;
            String pw = new String(pass.getPassword());
            if (blank(est.getText()) || blank(addr.getText()) || blank(user.getText()) || pw.isEmpty()) {
                err(null, "Preencha todos os campos."); continue;
            }
            if (!pw.equals(new String(pass2.getPassword()))) { err(null, "As senhas não conferem."); continue; }
            data.estName = est.getText().trim(); data.estAddress = addr.getText().trim();
            data.users.add(new User(user.getText().trim(), pw, true));
            save();
            return true;
        }
    }

    // ===================== LOGIN =====================
    static class LoginFrame extends JFrame {
        LoginFrame() {
            super("Gerenciador de Comandas - Login");
            setDefaultCloseOperation(EXIT_ON_CLOSE);
            final JTextField user = new JTextField(); final JPasswordField pass = new JPasswordField();
            final JPanel p = new JPanel(new GridLayout(0, 1, 0, 8));
            p.setBorder(BorderFactory.createEmptyBorder(16, 16, 16, 16));
            final JLabel title = new JLabel(data.estName, SwingConstants.CENTER);
            title.setFont(title.getFont().deriveFont(Font.BOLD, 18f));
            p.add(title); p.add(row("Usuário:", user)); p.add(row("Senha:", pass));
            final JButton ok = new JButton("Entrar");
            p.add(ok);
            final Runnable login = new Runnable() { public void run() {
                String h = hash(new String(pass.getPassword()));
                for (User u : data.users)
                    if (u.name.equalsIgnoreCase(user.getText().trim()) && u.hash.equals(h)) {
                        openAccess(u);
                        new MainFrame(u).setVisible(true); dispose(); return;
                    }
                err(LoginFrame.this, "Usuário ou senha inválidos.");
            } };
            ok.addActionListener(new ActionListener() { public void actionPerformed(ActionEvent e) { login.run(); } });
            pass.addActionListener(new ActionListener() { public void actionPerformed(ActionEvent e) { login.run(); } });
            getRootPane().setDefaultButton(ok);
            setContentPane(p); pack(); setSize(360, getHeight()); setLocationRelativeTo(null);
        }
    }

    // ===================== TELA PRINCIPAL =====================
    static class MainFrame extends JFrame {
        final User current;
        // Comanda
        final List<Item> items = new ArrayList<>();
        DefaultTableModel itemModel = model("Qtd", "Produto", "Obs.", "Unit.", "Subtotal");
        JTable itemTable, searchTable;
        JTabbedPane catTabs = new JTabbedPane();
        JPanel catalogCards = new JPanel(new CardLayout());
        JTextField prodSearch = new JTextField();
        DefaultTableModel searchModel = model("Produto", "Sub-aba", "Preço");
        final List<Product> searchShown = new ArrayList<>();
        JComboBox<String> prodCatBox = new JComboBox<>();
        DefaultTableModel catModel = model("Sub-aba", "Produtos cadastrados");
        JComboBox<String> cutBox = new JComboBox<>(CUT_NAMES);
        final List<Integer> rowItem = new ArrayList<>();   // linha da tabela -> índice do item
        JSpinner qty = new JSpinner(new SpinnerNumberModel(1, 1, 999, 1));
        JTextField obs = new JTextField(), ref = new JTextField(10), paidField = new JTextField(10);
        JComboBox<String> payBox = new JComboBox<>(new String[]{"Dinheiro", "PIX", "Cartão de Crédito", "Cartão de Débito"});
        JComboBox<String> printerBox = new JComboBox<>(), widthBox = new JComboBox<>(new String[]{"80 mm (48 col.)", "58 mm (32 col.)"});
        JLabel totalLbl = new JLabel("R$ 0,00"), changeLbl = new JLabel("R$ 0,00");
        JPanel paidPanel;
        JLabel printerStatus = new JLabel(" ");
        boolean updatingPrinters = false, scanning = false;
        String lastSig = null;
        Runnable searchRefresh = new Runnable() { public void run() { } };
        Runnable accessRefresh = new Runnable() { public void run() { } };
        float curScale = 1f;
        final javax.swing.Timer scaleTimer = new javax.swing.Timer(50, new ActionListener() {
            public void actionPerformed(ActionEvent e) { rescale(false); }
        });
        // Admin
        DefaultTableModel admProdModel = model("Produto", "Sub-aba", "Preço"), userModel = model("Usuário", "Perfil");
        DefaultTableModel admExtraModel = model("Porção extra", "Valor");

        MainFrame(User u) {
            super("Comandas - " + data.estName + "  |  Usuário: " + u.name + (u.admin ? " (ADM)" : ""));
            current = u;
            setDefaultCloseOperation(EXIT_ON_CLOSE);
            JTabbedPane tabs = new JTabbedPane();
            tabs.setTabLayoutPolicy(JTabbedPane.WRAP_TAB_LAYOUT);     // abas quebram em mais de uma linha (sem setas de rolagem)
            tabs.addTab("Comanda", buildOrderTab());
            tabs.addTab("Buscar comandas", buildSearchTab());
            tabs.addChangeListener(new ChangeListener() { public void stateChanged(ChangeEvent e) { searchRefresh.run(); accessRefresh.run(); } });
            if (u.admin) {
                tabs.addTab("Produtos", buildProductsTab());
                tabs.addTab("Sub-abas", buildCategoriesTab());
                tabs.addTab("Usuários", buildUsersTab());
                tabs.addTab("Estabelecimento", buildEstTab());
                tabs.addTab("Relatório", buildReportTab());
                tabs.addTab("Histórico de acesso", buildAccessTab());
            }
            final JButton logout = new JButton("Sair");
            logout.addActionListener(new ActionListener() { public void actionPerformed(ActionEvent e) { closeAccess(); new LoginFrame().setVisible(true); dispose(); } });
            final JPanel top = new WrapPanel(FlowLayout.RIGHT); top.add(logout);
            add(top, BorderLayout.NORTH); add(tabs, BorderLayout.CENTER);
            refreshCategories();
            Dimension sc = Toolkit.getDefaultToolkit().getScreenSize();
            setMinimumSize(new Dimension(680, 500));
            setSize(Math.min(1100, sc.width - 30), Math.min(720, sc.height - 60));
            setLocationRelativeTo(null);
            addWindowListener(new WindowAdapter() { public void windowClosing(WindowEvent e) { closeAccess(); } });
            addComponentListener(new ComponentAdapter() {
                public void componentResized(ComponentEvent e) { scaleTimer.restart(); }
            });
            rescale(true);
        }

        /** Ajusta o tamanho de botões, campos, abas e tabelas ao tamanho atual da janela (sem barras de rolagem). */
        void rescale(boolean force) {
            float s = Math.min(getWidth() / REF_W, getHeight() / REF_H);
            s = Math.max(MIN_SCALE, Math.min(MAX_SCALE, s));
            if (!force && Math.abs(s - curScale) < 0.02f) return;
            curScale = s;
            applyScale(getContentPane(), s);
            getContentPane().revalidate();
            getContentPane().repaint();
        }

        // ---------- ABA COMANDA ----------
        JPanel buildOrderTab() {
            final JPanel root = new JPanel(new GridLayout(1, 2, 10, 0));
            root.setBorder(BorderFactory.createEmptyBorder(10, 10, 10, 10));

            // Esquerda: produtos
            final JPanel left = new JPanel(new BorderLayout(0, 8));
            left.setBorder(BorderFactory.createTitledBorder("Produtos cadastrados"));
            final JPanel srch = new JPanel(new BorderLayout(6, 0));
            final JButton srchClear = new JButton("Limpar");
            srch.add(new JLabel("Pesquisar produto:"), BorderLayout.WEST);
            srch.add(prodSearch, BorderLayout.CENTER);
            srch.add(srchClear, BorderLayout.EAST);
            left.add(srch, BorderLayout.NORTH);
            searchTable = new JTable(searchModel);
            searchTable.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
            catTabs.setTabLayoutPolicy(JTabbedPane.WRAP_TAB_LAYOUT);   // sub-abas quebram de linha em vez de rolar
            catalogCards.add(catTabs, "tabs");
            catalogCards.add(new JScrollPane(searchTable), "search");
            left.add(catalogCards, BorderLayout.CENTER);
            srchClear.addActionListener(new ActionListener() { public void actionPerformed(ActionEvent e) { prodSearch.setText(""); } });
            prodSearch.getDocument().addDocumentListener(new javax.swing.event.DocumentListener() {
                public void insertUpdate(javax.swing.event.DocumentEvent e) { updateSearch(); }
                public void removeUpdate(javax.swing.event.DocumentEvent e) { updateSearch(); }
                public void changedUpdate(javax.swing.event.DocumentEvent e) { updateSearch(); }
            });
            final JPanel add = new VPanel(6);
            add.add(row("Quantidade:", qty));
            add.add(row("Observação:", obs));
            final JButton addBtn = new JButton("Adicionar à comanda");
            addBtn.addActionListener(new ActionListener() { public void actionPerformed(ActionEvent e) { addItem(); } });
            add.add(addBtn);
            left.add(add, BorderLayout.SOUTH);

            // Direita: comanda
            final JPanel right = new JPanel(new BorderLayout(0, 8));
            right.setBorder(BorderFactory.createTitledBorder("Comanda atual"));
            final JPanel head = new VPanel(4);
            head.add(row("Cliente:", ref));
            right.add(head, BorderLayout.NORTH);
            itemTable = new JTable(itemModel);
            right.add(new JScrollPane(itemTable), BorderLayout.CENTER);

            final JPanel bottom = new VPanel(6);
            final JButton rem = new JButton("Remover item selecionado");
            rem.addActionListener(new ActionListener() { public void actionPerformed(ActionEvent e) {
                int r = itemTable.getSelectedRow();
                if (r >= 0 && r < rowItem.size()) {
                    items.remove(rowItem.get(r).intValue());
                    if (!hasFoodItem()) {   // sem prato de Comida, os Acompanhamentos extras não ficam sozinhos
                        boolean removed = false;
                        for (Iterator<Item> it = items.iterator(); it.hasNext(); )
                            if (it.next().acomp) { it.remove(); removed = true; }
                        if (removed) info(MainFrame.this, "Os Acompanhamentos extras foram removidos, pois não há mais item de Comida na comanda.");
                    }
                    refreshItems();
                }
            } });
            bottom.add(rem);
            totalLbl.setFont(totalLbl.getFont().deriveFont(Font.BOLD, 22f));
            bottom.add(row("TOTAL:", totalLbl));
            bottom.add(row("Pagamento:", payBox));

            paidPanel = new VPanel(6);
            paidPanel.add(row("Valor pago (R$):", paidField));
            changeLbl.setFont(changeLbl.getFont().deriveFont(Font.BOLD, 16f));
            paidPanel.add(row("Troco:", changeLbl));
            bottom.add(paidPanel);
            payBox.addActionListener(new ActionListener() { public void actionPerformed(ActionEvent e) { paidPanel.setVisible(isCash()); updateChange(); } });
            paidField.getDocument().addDocumentListener(new javax.swing.event.DocumentListener() {
                public void insertUpdate(javax.swing.event.DocumentEvent e) { updateChange(); }
                public void removeUpdate(javax.swing.event.DocumentEvent e) { updateChange(); }
                public void changedUpdate(javax.swing.event.DocumentEvent e) { updateChange(); }
            });

            // impressoras (detecção automática)
            final JButton detect = new JButton("Detectar");
            detect.addActionListener(new ActionListener() { public void actionPerformed(ActionEvent e) { scanPrinters(true); } });
            final JPanel pp = new JPanel(new BorderLayout(6, 0));
            pp.add(printerBox, BorderLayout.CENTER); pp.add(detect, BorderLayout.EAST);
            bottom.add(row("Impressora:", pp));
            printerStatus.setFont(printerStatus.getFont().deriveFont(Font.PLAIN, 11f));
            bottom.add(printerStatus);
            printerBox.addActionListener(new ActionListener() { public void actionPerformed(ActionEvent e) {
                if (updatingPrinters || printerBox.getSelectedItem() == null) return;
                data.lastPrinter = (String) printerBox.getSelectedItem(); data.manualPrinter = true; save();
                printerStatus.setText("Impressora escolhida manualmente. Clique em Detectar para voltar ao automático.");
            } });
            scanPrinters(false);
            new javax.swing.Timer(5000, new ActionListener() { public void actionPerformed(ActionEvent e) { scanPrinters(false); } }).start();   // rastreia novas impressoras a cada 5 s
            cutBox.setSelectedIndex(data.cutMode);
            cutBox.addActionListener(new ActionListener() { public void actionPerformed(ActionEvent e) {
                data.cutMode = cutBox.getSelectedIndex(); save();
            } });
            final JPanel paperPanel = new JPanel(new GridLayout(1, 2, 6, 0));
            paperPanel.add(widthBox); paperPanel.add(cutBox);
            bottom.add(row("Papel / corte:", paperPanel));

            final JPanel btns = new JPanel(new GridLayout(1, 3, 6, 0));
            final JButton preview = new JButton("Visualizar"), print = new JButton("Imprimir comanda"), clear = new JButton("Nova comanda");
            preview.addActionListener(new ActionListener() { public void actionPerformed(ActionEvent e) { finishOrder(false, false); } });
            print.addActionListener(new ActionListener() { public void actionPerformed(ActionEvent e) { finishOrder(true, true); } });
            clear.addActionListener(new ActionListener() { public void actionPerformed(ActionEvent e) {
                if (items.isEmpty() || JOptionPane.showConfirmDialog(MainFrame.this, "Descartar a comanda atual?", "Nova comanda",
                        JOptionPane.YES_NO_OPTION) == JOptionPane.YES_OPTION) resetOrder();
            } });
            for (JButton b : new JButton[]{preview, print, clear}) b.setMargin(new Insets(2, 4, 2, 4));   // evita texto cortado em janela pequena
            btns.add(preview); btns.add(print); btns.add(clear);
            bottom.add(btns);
            right.add(bottom, BorderLayout.SOUTH);

            root.add(left); root.add(right);
            return root;   // sem rolagem: tudo se ajusta (redimensiona) ao tamanho da janela
        }


        // ---------- DETECÇÃO / SELEÇÃO AUTOMÁTICA DE IMPRESSORA ----------
        void scanPrinters(final boolean force) {
            if (scanning) return;
            scanning = true;
            new SwingWorker<List<PrinterInfo>, Void>() {
                protected List<PrinterInfo> doInBackground() { return detectPrinters(); }
                protected void done() {
                    try { applyPrinters(get(), force); } catch (Exception ignored) { }
                    scanning = false;
                }
            }.execute();
        }

        void applyPrinters(List<PrinterInfo> list, boolean force) {
            StringBuilder sb = new StringBuilder();
            for (PrinterInfo p : list) sb.append(p.name).append('|').append(p.port).append(';');
            String sig = sb.toString();
            if (!force && sig.equals(lastSig)) return;      // nada mudou
            lastSig = sig;

            String current = (String) printerBox.getSelectedItem();
            if (force) { data.manualPrinter = false; data.lastPrinter = null; save(); }

            updatingPrinters = true;
            printerBox.removeAllItems();
            for (PrinterInfo p : list) printerBox.addItem(p.name);

            PrinterInfo chosen = null;
            if (data.manualPrinter && data.lastPrinter != null)
                for (PrinterInfo p : list) if (p.name.equals(data.lastPrinter)) chosen = p;
            if (chosen == null && !list.isEmpty() && list.get(0).thermal()) chosen = list.get(0);
            if (chosen == null && current != null && !force)
                for (PrinterInfo p : list) if (p.name.equals(current)) chosen = p;
            if (chosen == null) {
                PrintService def = PrintServiceLookup.lookupDefaultPrintService();
                if (def != null) for (PrinterInfo p : list) if (p.name.equals(def.getName())) chosen = p;
            }
            if (chosen == null && !list.isEmpty()) chosen = list.get(0);

            if (chosen != null) {
                printerBox.setSelectedItem(chosen.name);
                String t = (chosen.name + " " + chosen.driver).toLowerCase();
                if (t.contains("58")) widthBox.setSelectedIndex(1);
                else if (t.contains("80")) widthBox.setSelectedIndex(0);
                boolean manual = data.manualPrinter && chosen.name.equals(data.lastPrinter);
                String porta = chosen.port.isEmpty() ? "" : " (porta " + chosen.port + ")";
                if (manual) printerStatus.setText("Impressora escolhida manualmente. Clique em Detectar para voltar ao automático.");
                else if (chosen.thermal()) printerStatus.setText("✔ Térmica detectada e selecionada: " + chosen.name + porta);
                else printerStatus.setText("Nenhuma térmica identificada. Usando: " + chosen.name + " (escolha outra se necessário)");
            } else {
                printerStatus.setText("Nenhuma impressora encontrada. Conecte a térmica e aguarde alguns segundos.");
            }
            updatingPrinters = false;
        }

        boolean isCash() { return "Dinheiro".equals(payBox.getSelectedItem()); }

        BigDecimal orderTotal() {
            BigDecimal t = BigDecimal.ZERO;
            for (Item i : items) t = t.add(i.total());
            return t;
        }

        void fillCatModel() {
            catModel.setRowCount(0);
            for (String c : data.categories) {
                int n = 0;
                for (Product p : data.products) if (c.equals(p.category)) n++;
                catModel.addRow(new Object[]{c, n});
            }
        }

        void refreshProducts() {
            fillCatModel();
            admProdModel.setRowCount(0);
            for (Product p : data.products) admProdModel.addRow(new Object[]{p.name, p.category, money(p.price)});
            admExtraModel.setRowCount(0);
            for (Product p : data.extras) admExtraModel.addRow(new Object[]{p.name, money(p.price)});
            rebuildCatalog();
        }

        void refreshCategories() {
            fillCatModel();
            Object sel = prodCatBox.getSelectedItem();
            prodCatBox.removeAllItems();
            for (String c : data.categories) prodCatBox.addItem(c);
            if (sel != null) prodCatBox.setSelectedItem(sel);
            refreshProducts();
        }

        void rebuildCatalog() {
            int sel = catTabs.getSelectedIndex();
            catTabs.removeAll();
            for (String c : data.categories) {
                List<Product> list = new ArrayList<>();
                DefaultTableModel m = model("Produto", "Preço");
                for (Product p : data.products)
                    if (c.equals(p.category)) { list.add(p); m.addRow(new Object[]{p.name, money(p.price)}); }
                JTable t = new JTable(m);
                t.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
                JScrollPane sp = new JScrollPane(t);
                sp.putClientProperty("table", t);
                sp.putClientProperty("list", list);
                if (isFood(c)) {   // Comida: sub-submenu "Acompanhamento extra"
                    List<Product> elist = new ArrayList<>(data.extras);
                    DefaultTableModel em = model("Porção extra", "Valor");
                    for (Product p : elist) em.addRow(new Object[]{p.name, money(p.price)});
                    JTable et = new JTable(em);
                    et.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
                    JScrollPane esp = new JScrollPane(et);
                    esp.putClientProperty("table", et);
                    esp.putClientProperty("list", elist);
                    esp.putClientProperty("kind", "acomp");
                    JTabbedPane sub = new JTabbedPane();
                    sub.addTab("Pratos", sp);
                    sub.addTab("Acompanhamento extra", esp);
                    catTabs.addTab(c, sub);
                } else {
                    catTabs.addTab(c, sp);
                }
            }
            // Sub-aba "Porção extra": mesmos itens cadastrados em Comida > Acompanhamento extra
            List<Product> plist = new ArrayList<>(data.extras);
            DefaultTableModel pm = model("Porção extra", "Valor");
            for (Product px : plist) pm.addRow(new Object[]{px.name, money(px.price)});
            JTable pt = new JTable(pm);
            pt.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
            JScrollPane psp = new JScrollPane(pt);
            psp.putClientProperty("table", pt);
            psp.putClientProperty("list", plist);
            psp.putClientProperty("kind", "porcao");
            catTabs.addTab("Porção extra", psp);
            if (sel >= 0 && sel < catTabs.getTabCount()) catTabs.setSelectedIndex(sel);
            applyScale(catTabs, curScale);
            updateSearch();
        }

        void updateSearch() {
            String key = norm(prodSearch.getText().trim());
            CardLayout cl = (CardLayout) catalogCards.getLayout();
            if (key.isEmpty()) { cl.show(catalogCards, "tabs"); return; }
            searchShown.clear(); searchModel.setRowCount(0);
            for (Product p : data.products)
                if (norm(p.name).contains(key)) {
                    searchShown.add(p);
                    searchModel.addRow(new Object[]{p.name, p.category, money(p.price)});
                }
            for (Product p : data.extras)
                if (norm(p.name).contains(key) || norm("acompanhamento extra").contains(key)) {
                    searchShown.add(p);
                    searchModel.addRow(new Object[]{p.name, "Porção extra / Acomp. extra", money(p.price)});
                }
            cl.show(catalogCards, "search");
        }

        @SuppressWarnings("unchecked")
        Product selectedProduct() {
            if (!prodSearch.getText().trim().isEmpty()) {
                int r = searchTable.getSelectedRow();
                return (r >= 0 && r < searchShown.size()) ? searchShown.get(r) : null;
            }
            Component c = catTabs.getSelectedComponent();
            if (c instanceof JTabbedPane) c = ((JTabbedPane) c).getSelectedComponent();   // Comida > Acompanhamento extra
            if (!(c instanceof JScrollPane)) return null;
            JScrollPane sp = (JScrollPane) c;
            final JTable t = (JTable) sp.getClientProperty("table");
            List<Product> list = (List<Product>) sp.getClientProperty("list");
            int r = t.getSelectedRow();
            return (r >= 0 && r < list.size()) ? list.get(r) : null;
        }

        void refreshItems() {
            itemModel.setRowCount(0); rowItem.clear();
            for (int k = 0; k < items.size(); k++) {
                Item i = items.get(k);
                itemModel.addRow(new Object[]{i.qty, i.name, i.obs, money(i.unitBase()), money(i.total())});
                rowItem.add(k);
                if (i.opt != null)        // cada opção aparece logo abaixo do item
                    for (String part : optParts(i.opt)) {
                        boolean plus = "Com leite".equals(part) && i.extra != null && i.extra.signum() > 0;
                        itemModel.addRow(new Object[]{"", "    > " + part, "", "", plus ? "+ " + money(i.extra.multiply(BigDecimal.valueOf(i.qty))) : ""});
                        rowItem.add(k);
                    }
            }
            totalLbl.setText(money(orderTotal()));
            updateChange();
        }

        void updateChange() {
            if (!isCash()) return;
            BigDecimal paid = parse(paidField.getText());
            if (paid == null) { changeLbl.setText("R$ 0,00"); return; }
            BigDecimal c = paid.subtract(orderTotal());
            changeLbl.setText(c.signum() < 0 ? "Falta " + money(c.negate()) : money(c));
        }

        void addItem() {
            Product p = selectedProduct();
            if (p == null) { err(this, "Selecione um produto."); return; }
            int q = (Integer) qty.getValue();
            String o = obs.getText().trim();
            String opt = null; BigDecimal extra = BigDecimal.ZERO;
            if (isJuice(p.category)) {
                opt = askJuiceOption(p);
                if (opt == null) return;                         // cancelou
                if (opt.indexOf("Com leite") >= 0) extra = MILK_EXTRA; // + R$ 1,00 por suco com leite
            }
            String kind = selectedExtraKind(p);
            if ("acomp".equals(kind) && !hasFoodItem()) {
                err(this, "O Acompanhamento extra só pode ser adicionado junto com um item da sub-aba Comida.\nAdicione primeiro um prato de Comida à comanda.");
                return;
            }
            BigDecimal unit = p.price.add(extra);
            String itemName = "acomp".equals(kind) ? "Extra: " + p.name
                    : "porcao".equals(kind) ? "Porção extra: " + p.name : p.name;
            // soma se já houver o mesmo item com a mesma observação e a mesma opção
            for (Item i : items)
                if (i.name.equals(itemName) && same(i.obs, o) && same(i.opt, opt) && i.price.compareTo(unit) == 0) {
                    i.qty += q; refreshItems(); resetAddFields(); return;
                }
            Item added = new Item(itemName, unit, q, o, opt, opt == null ? null : extra);
            added.food = kind == null && isFood(p.category);
            added.acomp = "acomp".equals(kind);
            items.add(added);
            refreshItems(); resetAddFields();
        }

        static boolean same(String a, String b) {
            return (a == null ? "" : a).equals(b == null ? "" : b);
        }

        static boolean isJuice(String cat) { return cat != null && norm(cat).equals("sucos"); }
        boolean hasFoodItem() {
            for (Item i : items) if (i.food) return true;
            return false;
        }

        /** null = não é porção extra; "acomp" = Acompanhamento extra (exige prato de Comida); "porcao" = sub-aba Porção extra. */
        String selectedExtraKind(Product p) {
            if (!isExtraPortion(p)) return null;
            if (!prodSearch.getText().trim().isEmpty()) return hasFoodItem() ? "acomp" : "porcao";   // vindo da busca
            Component c = catTabs.getSelectedComponent();
            if (c instanceof JTabbedPane) c = ((JTabbedPane) c).getSelectedComponent();
            if (c instanceof JScrollPane) {
                Object k = ((JScrollPane) c).getClientProperty("kind");
                if (k != null) return k.toString();
            }
            return "acomp";
        }

        static boolean isFood(String cat) { return cat != null && norm(cat).equals("comida"); }
        static boolean isExtraPortion(Product p) {
            for (Product x : data.extras) if (x == p) return true;
            return false;
        }

        /** Abre a janela de opções do suco. Pode marcar mais de uma (ex.: Com açúcar + Com leite). Retorna null se cancelar. */
        String askJuiceOption(Product p) {
            final JCheckBox[] cb = new JCheckBox[JUICE_OPTS.length];
            JPanel panel = new JPanel(new GridLayout(0, 1, 0, 4));
            JLabel t = new JLabel(p.name + "  -  " + money(p.price));
            t.setFont(t.getFont().deriveFont(Font.BOLD));
            panel.add(t);
            panel.add(new JLabel("Marque uma ou mais opções:"));
            for (int i = 0; i < JUICE_OPTS.length; i++) {
                cb[i] = new JCheckBox(JUICE_OPTS[i] + (i == 2 ? "  (+ " + money(MILK_EXTRA) + ")" : ""), i == 0);
                panel.add(cb[i]);
            }
            // "Com açúcar" e "Sem açúcar" não podem ficar marcadas juntas
            cb[0].addActionListener(new ActionListener() { public void actionPerformed(ActionEvent e) { if (cb[0].isSelected()) cb[1].setSelected(false); } });
            cb[1].addActionListener(new ActionListener() { public void actionPerformed(ActionEvent e) { if (cb[1].isSelected()) cb[0].setSelected(false); } });
            while (true) {
                int r = JOptionPane.showConfirmDialog(this, panel, "Opções do suco",
                        JOptionPane.OK_CANCEL_OPTION, JOptionPane.PLAIN_MESSAGE);
                if (r != JOptionPane.OK_OPTION) return null;
                StringBuilder sb = new StringBuilder();
                for (int i = 0; i < cb.length; i++)
                    if (cb[i].isSelected()) { if (sb.length() > 0) sb.append(" + "); sb.append(JUICE_OPTS[i]); }
                if (sb.length() > 0) return sb.toString();
                err(this, "Marque pelo menos uma opção.");
            }
        }

        void resetAddFields() { qty.setValue(1); obs.setText(""); }

        void resetOrder() {
            items.clear(); ref.setText(""); paidField.setText(""); obs.setText(""); qty.setValue(1);
            refreshItems();
        }

        void finishOrder(boolean print, boolean closeAfter) {
            if (items.isEmpty()) { err(this, "A comanda está vazia."); return; }
            if (print && blank(ref.getText())) {
                err(this, "Informe o nome do cliente para imprimir a comanda.");
                ref.requestFocusInWindow();
                return;
            }
            BigDecimal total = orderTotal(), paid = null, change = null;
            if (isCash()) {
                paid = parse(paidField.getText());
                if (paid == null) { err(this, "Informe o valor pago em dinheiro."); return; }
                if (paid.compareTo(total) < 0) { err(this, "O valor pago é menor que o total."); return; }
                change = paid.subtract(total);
            }
            int w = widthBox.getSelectedIndex() == 0 ? 48 : 32;
            Date now = new Date();
            String text = buildReceipt(items, ref.getText().trim(), (String) payBox.getSelectedItem(),
                    total, paid, change, w, now, false, current.name);
            if (!print) {
                JTextArea ta = new JTextArea(text);
                ta.setFont(new Font(Font.MONOSPACED, Font.PLAIN, 13)); ta.setEditable(false);
                JOptionPane.showMessageDialog(this, new JScrollPane(ta), "Pré-visualização", JOptionPane.PLAIN_MESSAGE);
                return;
            }
            if (printerBox.getSelectedItem() == null) { err(this, "Nenhuma impressora encontrada."); return; }
            try {
                printThermal((String) printerBox.getSelectedItem(), text);
            } catch (Exception ex) {
                err(this, "Falha ao imprimir: " + ex.getMessage()); return;
            }
            if (isCash()) info(this, "Troco a devolver: " + money(change));
            if (closeAfter) {
                Sale sale = new Sale(0, now, (String) payBox.getSelectedItem(), total, current.name);
                sale.ref = ref.getText().trim(); sale.paid = paid; sale.change = change;
                sale.items = new ArrayList<>();
                for (Item i : items) sale.items.add(new Item(i.name, i.price, i.qty, i.obs, i.opt, i.extra));
                data.sales.add(sale);
                save();
                resetOrder();
                searchRefresh.run();
            }
        }

        // ---------- ABA BUSCAR / REIMPRIMIR COMANDAS (TODOS) - separadas por data de emissão ----------
        JPanel buildSearchTab() {
            final SimpleDateFormat DT = new SimpleDateFormat("dd/MM/yyyy HH:mm:ss");
            final SimpleDateFormat DD = new SimpleDateFormat("dd/MM/yyyy");
            final SimpleDateFormat DK = new SimpleDateFormat("yyyyMMdd");
            final List<Sale> shown = new ArrayList<>();
            final List<String> dateKeys = new ArrayList<>();   // "" = todas as datas
            final boolean[] busy = {false};

            final JPanel p = new JPanel(new BorderLayout(0, 8));
            p.setBorder(BorderFactory.createEmptyBorder(10, 10, 10, 10));

            final JTextField q = new JTextField(24);
            final JButton clear = new JButton("Limpar");
            final JPanel top = new WrapPanel(FlowLayout.LEFT);
            top.add(new JLabel("Buscar por nome do cliente:")); top.add(q); top.add(clear);
            p.add(top, BorderLayout.NORTH);

            final DefaultListModel<String> dm = new DefaultListModel<>();
            final JList<String> dateList = new JList<>(dm);
            dateList.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
            final JScrollPane dateScroll = new JScrollPane(dateList);
            dateScroll.setBorder(BorderFactory.createTitledBorder("Data de emissão"));
            dateScroll.setPreferredSize(new Dimension(200, 100));

            final DefaultTableModel sm = model("Cliente", "Data e hora", "Pagamento", "Total", "Atendente");
            final JTable t = new JTable(sm);
            t.setRowHeight(24);
            t.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
            final JSplitPane split = new JSplitPane(JSplitPane.HORIZONTAL_SPLIT, dateScroll, new JScrollPane(t));
            split.setDividerLocation(210); split.setResizeWeight(0);
            p.add(split, BorderLayout.CENTER);

            final JLabel count = new JLabel(" ");
            final JButton view = new JButton("Visualizar"), reprint = new JButton("Reimprimir selecionada");
            final JPanel bottom = new NoCache(new BorderLayout());
            final JPanel btns = new WrapPanel(FlowLayout.RIGHT);
            btns.add(view); btns.add(reprint);
            if (current.admin) {   // somente ADM pode apagar o histórico de comandas vendidas
                final JButton clearHist = new JButton("Limpar histórico");
                btns.add(clearHist);
                clearHist.addActionListener(new ActionListener() { public void actionPerformed(ActionEvent e) {
                    if (clearSalesHistory()) searchRefresh.run();
                } });
            }
            bottom.add(count, BorderLayout.NORTH); bottom.add(btns, BorderLayout.CENTER);
            p.add(bottom, BorderLayout.SOUTH);

            final Runnable refresh = new Runnable() { public void run() {
                String key = norm(q.getText().trim());
                int si = dateList.getSelectedIndex();
                String selKey = (si >= 0 && si < dateKeys.size()) ? dateKeys.get(si) : "";

                List<Sale> all = new ArrayList<>();
                for (Sale sl : data.sales) {
                    if (sl.items == null) continue;                  // vendas antigas, sem detalhes
                    String name = sl.ref == null ? "" : sl.ref;
                    if (!key.isEmpty() && !norm(name).contains(key)) continue;
                    all.add(sl);
                }
                Collections.sort(all, new Comparator<Sale>() {      // mais recentes primeiro
                    public int compare(Sale x, Sale y) { return y.when.compareTo(x.when); }
                });

                Map<String, Integer> counts = new LinkedHashMap<>();
                Map<String, String> labels = new HashMap<>();
                for (Sale sl : all) {
                    String k = DK.format(sl.when);
                    Integer c = counts.get(k);
                    counts.put(k, c == null ? 1 : c + 1);
                    labels.put(k, DD.format(sl.when));
                }

                busy[0] = true;
                dm.clear(); dateKeys.clear();
                dm.addElement("Todas as datas (" + all.size() + ")"); dateKeys.add("");
                int sel = 0;
                for (Map.Entry<String, Integer> en : counts.entrySet()) {
                    dm.addElement(labels.get(en.getKey()) + "  (" + en.getValue() + ")");
                    dateKeys.add(en.getKey());
                    if (en.getKey().equals(selKey)) sel = dateKeys.size() - 1;
                }
                dateList.setSelectedIndex(sel);
                busy[0] = false;

                String curKey = dateKeys.get(sel);
                shown.clear(); sm.setRowCount(0);
                BigDecimal sum = BigDecimal.ZERO;
                for (Sale sl : all) {
                    if (!curKey.isEmpty() && !DK.format(sl.when).equals(curKey)) continue;
                    String name = sl.ref == null ? "" : sl.ref;
                    shown.add(sl); sum = sum.add(sl.total);
                    sm.addRow(new Object[]{name.isEmpty() ? "(sem nome)" : name, DT.format(sl.when), sl.payment, money(sl.total), sl.user});
                }
                count.setText(shown.size() + " comanda(s)  |  Total: " + money(sum));
            } };
            searchRefresh = refresh;
            refresh.run();

            dateList.addListSelectionListener(new ListSelectionListener() { public void valueChanged(ListSelectionEvent e) {
                if (!busy[0] && !e.getValueIsAdjusting()) refresh.run();
            } });
            q.getDocument().addDocumentListener(new javax.swing.event.DocumentListener() {
                public void insertUpdate(javax.swing.event.DocumentEvent e) { refresh.run(); }
                public void removeUpdate(javax.swing.event.DocumentEvent e) { refresh.run(); }
                public void changedUpdate(javax.swing.event.DocumentEvent e) { refresh.run(); }
            });
            clear.addActionListener(new ActionListener() { public void actionPerformed(ActionEvent e) { q.setText(""); } });

            final Runnable doView = new Runnable() { public void run() {
                int r = t.getSelectedRow();
                if (r < 0) { err(MainFrame.this, "Selecione uma comanda."); return; }
                JTextArea ta = new JTextArea(receiptFor(shown.get(r)));
                ta.setFont(new Font(Font.MONOSPACED, Font.PLAIN, 13)); ta.setEditable(false);
                JOptionPane.showMessageDialog(MainFrame.this, new JScrollPane(ta), "Comanda", JOptionPane.PLAIN_MESSAGE);
            } };
            view.addActionListener(new ActionListener() { public void actionPerformed(ActionEvent e) { doView.run(); } });
            t.addMouseListener(new java.awt.event.MouseAdapter() {
                public void mouseClicked(java.awt.event.MouseEvent e) { if (e.getClickCount() == 2) doView.run(); }
            });
            reprint.addActionListener(new ActionListener() { public void actionPerformed(ActionEvent e) {
                int r = t.getSelectedRow();
                if (r < 0) { err(MainFrame.this, "Selecione uma comanda para reimprimir."); return; }
                if (printerBox.getSelectedItem() == null) { err(MainFrame.this, "Nenhuma impressora encontrada."); return; }
                try {
                    printThermal((String) printerBox.getSelectedItem(), receiptFor(shown.get(r)));
                } catch (Exception ex) { err(MainFrame.this, "Falha ao imprimir: " + ex.getMessage()); }
            } });
            return p;
        }

        /** Pede a senha do usuário que está logado. Retorna true somente se ela conferir. */
        boolean confirmPassword(String motivo) {
            final JPasswordField pf = new JPasswordField(16);
            pf.addAncestorListener(new javax.swing.event.AncestorListener() {
                public void ancestorAdded(javax.swing.event.AncestorEvent e) { pf.requestFocusInWindow(); }
                public void ancestorRemoved(javax.swing.event.AncestorEvent e) { }
                public void ancestorMoved(javax.swing.event.AncestorEvent e) { }
            });
            JPanel pn = new JPanel(new BorderLayout(0, 6));
            pn.add(new JLabel("<html>" + motivo + "<br>Digite a senha do usuário <b>" + current.name + "</b>:</html>"), BorderLayout.NORTH);
            pn.add(pf, BorderLayout.CENTER);
            int r = JOptionPane.showConfirmDialog(this, pn, "Confirmar senha", JOptionPane.OK_CANCEL_OPTION, JOptionPane.PLAIN_MESSAGE);
            if (r != JOptionPane.OK_OPTION) return false;
            if (!current.hash.equals(hash(new String(pf.getPassword())))) { err(this, "Senha incorreta. Nada foi apagado."); return false; }
            return true;
        }

        /** Apaga o histórico de comandas vendidas (só ADM, exige a senha do usuário logado). */
        boolean clearSalesHistory() {
            if (!current.admin) { err(this, "Somente administradores podem limpar o histórico."); return false; }
            int n = data.sales.size();
            if (n == 0) { info(this, "Não há comandas vendidas no histórico."); return false; }
            if (JOptionPane.showConfirmDialog(this,
                    "Apagar TODAS as " + n + " comanda(s) vendida(s) do histórico?\n"
                    + "Os totais da aba Relatório também serão zerados.\nEsta ação não pode ser desfeita.",
                    "Limpar histórico", JOptionPane.YES_NO_OPTION, JOptionPane.WARNING_MESSAGE) != JOptionPane.YES_OPTION) return false;
            if (!confirmPassword("Para apagar o histórico de comandas vendidas,")) return false;
            data.sales.clear();
            save();
            info(this, "Histórico de comandas vendidas apagado.");
            return true;
        }

        // ---------- ABA HISTÓRICO DE ACESSO (somente ADM) ----------
        static String accessOut(Access a, SimpleDateFormat DD, SimpleDateFormat HM) {
            if (a.out == null) return a == currentAccess ? "Em uso" : "Não registrada";
            return DD.format(a.out).equals(DD.format(a.in)) ? HM.format(a.out) : DD.format(a.out) + " " + HM.format(a.out);
        }

        static String accessTime(Access a) {
            if (a.out != null) return dur(a.out.getTime() - a.in.getTime());
            return a == currentAccess ? dur(System.currentTimeMillis() - a.in.getTime()) + " (em andamento)" : "—";
        }

        /** Texto no mesmo formato de cupom usado na 2ª via da comanda. */
        String accessText(List<Access> list, int w) {
            final SimpleDateFormat DD = new SimpleDateFormat("dd/MM/yyyy"), HM = new SimpleDateFormat("HH:mm:ss");
            String line = rpt("-", w);
            StringBuilder sb = new StringBuilder();
            for (String x : wrap(data.estName.toUpperCase(), w)) sb.append(center(x, w)).append('\n');
            for (String x : wrap(data.estAddress, w)) sb.append(center(x, w)).append('\n');
            sb.append(line).append('\n');
            sb.append(center("HISTORICO DE ACESSO", w)).append('\n');
            sb.append(center("Emitido: " + new SimpleDateFormat("dd/MM/yyyy HH:mm:ss").format(new Date()), w)).append('\n');
            sb.append(center("Por: " + current.name, w)).append('\n');
            sb.append(line).append('\n');
            for (Access a : list) {
                sb.append(pad("Usuario", a.user, w)).append('\n');
                sb.append(pad("Data", DD.format(a.in), w)).append('\n');
                sb.append(pad("Entrada", HM.format(a.in), w)).append('\n');
                sb.append(pad("Saida", accessOut(a, DD, HM), w)).append('\n');
                sb.append(pad("Tempo de acesso", accessTime(a), w)).append('\n');
                sb.append(line).append('\n');
            }
            sb.append(pad("Total de acessos", String.valueOf(list.size()), w)).append('\n');
            return sb.toString().replace("Não registrada", "Nao registrada").replace("—", "-");   // só ASCII/Cp860 na térmica
        }

        JPanel buildAccessTab() {
            final SimpleDateFormat DD = new SimpleDateFormat("dd/MM/yyyy"), HM = new SimpleDateFormat("HH:mm:ss");
            final List<Access> shown = new ArrayList<>();

            final JPanel p = new JPanel(new BorderLayout(0, 8));
            p.setBorder(BorderFactory.createEmptyBorder(10, 10, 10, 10));

            final JTextField q = new JTextField(20);
            final JButton clear = new JButton("Limpar");
            final JPanel top = new WrapPanel(FlowLayout.LEFT);
            top.add(new JLabel("Buscar por usuário:")); top.add(q); top.add(clear);
            p.add(top, BorderLayout.NORTH);

            final DefaultTableModel am = model("Usuário", "Data", "Entrada", "Saída", "Tempo de acesso");
            final JTable t = new JTable(am);
            t.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
            p.add(new JScrollPane(t), BorderLayout.CENTER);

            final JLabel count = new JLabel(" ");
            final JButton view = new JButton("Visualizar"), prt = new JButton("Imprimir");
            final JPanel bottom = new NoCache(new BorderLayout());
            final JPanel btns = new WrapPanel(FlowLayout.RIGHT);
            btns.add(view); btns.add(prt);
            bottom.add(count, BorderLayout.NORTH); bottom.add(btns, BorderLayout.CENTER);
            p.add(bottom, BorderLayout.SOUTH);

            final Runnable refresh = new Runnable() { public void run() {
                String key = norm(q.getText().trim());
                int sel = t.getSelectedRow();
                Access keep = (sel >= 0 && sel < shown.size()) ? shown.get(sel) : null;
                List<Access> all = new ArrayList<>();
                for (Access a : data.accesses) if (key.isEmpty() || norm(a.user).contains(key)) all.add(a);
                Collections.sort(all, new Comparator<Access>() {      // mais recentes primeiro
                    public int compare(Access x, Access y) { return y.in.compareTo(x.in); }
                });
                shown.clear(); am.setRowCount(0);
                for (Access a : all) {
                    shown.add(a);
                    am.addRow(new Object[]{a.user, DD.format(a.in), HM.format(a.in), accessOut(a, DD, HM), accessTime(a)});
                }
                int idx = keep == null ? -1 : shown.indexOf(keep);
                if (idx >= 0) t.setRowSelectionInterval(idx, idx);
                count.setText(shown.size() + " acesso(s)  |  Sem linha selecionada, Visualizar/Imprimir usam todos os acessos listados.");
            } };
            accessRefresh = refresh;
            refresh.run();

            q.getDocument().addDocumentListener(new javax.swing.event.DocumentListener() {
                public void insertUpdate(javax.swing.event.DocumentEvent e) { refresh.run(); }
                public void removeUpdate(javax.swing.event.DocumentEvent e) { refresh.run(); }
                public void changedUpdate(javax.swing.event.DocumentEvent e) { refresh.run(); }
            });
            clear.addActionListener(new ActionListener() { public void actionPerformed(ActionEvent e) { q.setText(""); } });

            // linha selecionada = só ela; nenhuma selecionada = todos os acessos listados
            final Runnable doView = new Runnable() { public void run() {
                if (!current.admin) return;
                if (shown.isEmpty()) { err(MainFrame.this, "Não há acessos para visualizar."); return; }
                int r = t.getSelectedRow();
                List<Access> sel = (r >= 0 && r < shown.size()) ? Collections.singletonList(shown.get(r)) : new ArrayList<Access>(shown);
                JTextArea ta = new JTextArea(accessText(sel, widthBox.getSelectedIndex() == 0 ? 48 : 32));
                ta.setFont(new Font(Font.MONOSPACED, Font.PLAIN, 13)); ta.setEditable(false);
                JScrollPane sp = new JScrollPane(ta);
                sp.setPreferredSize(new Dimension(480, 420));
                JOptionPane.showMessageDialog(MainFrame.this, sp, "Histórico de acesso", JOptionPane.PLAIN_MESSAGE);
            } };
            view.addActionListener(new ActionListener() { public void actionPerformed(ActionEvent e) { doView.run(); } });
            t.addMouseListener(new java.awt.event.MouseAdapter() {
                public void mouseClicked(java.awt.event.MouseEvent e) { if (e.getClickCount() == 2) doView.run(); }
            });
            prt.addActionListener(new ActionListener() { public void actionPerformed(ActionEvent e) {
                if (!current.admin) return;
                if (shown.isEmpty()) { err(MainFrame.this, "Não há acessos para imprimir."); return; }
                if (printerBox.getSelectedItem() == null) { err(MainFrame.this, "Nenhuma impressora encontrada."); return; }
                int r = t.getSelectedRow();
                List<Access> sel = (r >= 0 && r < shown.size()) ? Collections.singletonList(shown.get(r)) : new ArrayList<Access>(shown);
                try {
                    printThermal((String) printerBox.getSelectedItem(), accessText(sel, widthBox.getSelectedIndex() == 0 ? 48 : 32));
                } catch (Exception ex) { err(MainFrame.this, "Falha ao imprimir: " + ex.getMessage()); }
            } });
            return p;
        }

        String receiptFor(Sale sl) {
            return buildReceipt(sl.items, sl.ref == null ? "" : sl.ref, sl.payment,
                    sl.total, sl.paid, sl.change, widthBox.getSelectedIndex() == 0 ? 48 : 32, sl.when, true, sl.user);
        }

        static String norm(String s) {
            return java.text.Normalizer.normalize(s, java.text.Normalizer.Form.NFD).replaceAll("\\p{M}", "").toLowerCase();
        }

        // ---------- ABA PRODUTOS (ADM) ----------
        JPanel buildProductsTab() {
            final JTabbedPane sub = new JTabbedPane();
            sub.addTab("Produtos", buildProductsList());
            sub.addTab("Comida > Acompanhamento extra", buildExtrasTab());
            final JPanel holder = new JPanel(new BorderLayout());
            holder.add(sub, BorderLayout.CENTER);
            return holder;
        }

        // ---------- ADM: COMIDA > ACOMPANHAMENTO EXTRA (porções extras e valores) ----------
        JPanel buildExtrasTab() {
            final JPanel p = new JPanel(new BorderLayout(0, 8));
            p.setBorder(BorderFactory.createEmptyBorder(10, 10, 10, 10));
            p.add(new JLabel("Porções extras da Comida (ex.: arroz, feijão, farofa) com seus valores. Aparecem em Comanda > Comida > Acompanhamento extra."), BorderLayout.NORTH);
            final JTable t = new JTable(admExtraModel);
            t.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
            p.add(new JScrollPane(t), BorderLayout.CENTER);

            final JTextField name = new JTextField(18), price = new JTextField(8);
            final JButton add = new JButton("Cadastrar"), edit = new JButton("Atualizar selecionado"), del = new JButton("Excluir selecionado");
            final JPanel r1 = new WrapPanel(FlowLayout.LEFT), r2 = new WrapPanel(FlowLayout.LEFT);
            r1.add(new JLabel("Porção extra:")); r1.add(name); r1.add(new JLabel("Valor (R$):")); r1.add(price);
            r2.add(add); r2.add(edit); r2.add(del);
            p.add(stack(r1, r2), BorderLayout.SOUTH);

            t.getSelectionModel().addListSelectionListener(new ListSelectionListener() { public void valueChanged(ListSelectionEvent e) {
                int r = t.getSelectedRow();
                if (r >= 0 && r < data.extras.size()) {
                    Product pr = data.extras.get(r);
                    name.setText(pr.name); price.setText(pr.price.toPlainString().replace('.', ','));
                }
            } });
            add.addActionListener(new ActionListener() { public void actionPerformed(ActionEvent e) {
                BigDecimal v = parse(price.getText());
                if (blank(name.getText()) || v == null || v.signum() <= 0) { err(MainFrame.this, "Informe a porção e um valor válidos."); return; }
                data.extras.add(new Product(name.getText().trim(), v, "Acompanhamento extra")); save();
                name.setText(""); price.setText(""); refreshProducts();
            } });
            edit.addActionListener(new ActionListener() { public void actionPerformed(ActionEvent e) {
                int r = t.getSelectedRow(); BigDecimal v = parse(price.getText());
                if (r < 0 || r >= data.extras.size() || blank(name.getText()) || v == null || v.signum() <= 0) {
                    err(MainFrame.this, "Selecione uma porção e informe dados válidos."); return;
                }
                Product pr = data.extras.get(r);
                pr.name = name.getText().trim(); pr.price = v;
                save(); refreshProducts();
            } });
            del.addActionListener(new ActionListener() { public void actionPerformed(ActionEvent e) {
                int r = t.getSelectedRow();
                if (r >= 0 && r < data.extras.size() && JOptionPane.showConfirmDialog(MainFrame.this, "Excluir porção extra?", "Excluir", JOptionPane.YES_NO_OPTION) == JOptionPane.YES_OPTION) {
                    data.extras.remove(r); save(); name.setText(""); price.setText(""); refreshProducts();
                }
            } });
            return p;
        }

        JPanel buildProductsList() {
            final JPanel p = new JPanel(new BorderLayout(0, 8));
            p.setBorder(BorderFactory.createEmptyBorder(10, 10, 10, 10));
            final JTable t = new JTable(admProdModel);
            t.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
            p.add(new JScrollPane(t), BorderLayout.CENTER);

            final JTextField name = new JTextField(18), price = new JTextField(8);
            final JButton add = new JButton("Cadastrar"), edit = new JButton("Atualizar selecionado"), del = new JButton("Excluir selecionado");
            final JPanel r1 = new WrapPanel(FlowLayout.LEFT), r2 = new WrapPanel(FlowLayout.LEFT);
            r1.add(new JLabel("Nome:")); r1.add(name); r1.add(new JLabel("Preço (R$):")); r1.add(price);
            r1.add(new JLabel("Sub-aba:")); r1.add(prodCatBox);
            r2.add(add); r2.add(edit); r2.add(del);
            final JPanel f = stack(r1, r2);
            p.add(f, BorderLayout.SOUTH);

            t.getSelectionModel().addListSelectionListener(new ListSelectionListener() { public void valueChanged(ListSelectionEvent e) {
                int r = t.getSelectedRow();
                if (r >= 0 && r < data.products.size()) {
                    Product pr = data.products.get(r);
                    name.setText(pr.name); price.setText(pr.price.toPlainString().replace('.', ','));
                    prodCatBox.setSelectedItem(pr.category);
                }
            } });
            add.addActionListener(new ActionListener() { public void actionPerformed(ActionEvent e) {
                BigDecimal v = parse(price.getText());
                if (blank(name.getText()) || v == null || v.signum() <= 0) { err(MainFrame.this, "Informe nome e preço válidos."); return; }
                if (prodCatBox.getSelectedItem() == null) { err(MainFrame.this, "Cadastre uma sub-aba primeiro."); return; }
                data.products.add(new Product(name.getText().trim(), v, (String) prodCatBox.getSelectedItem())); save();
                name.setText(""); price.setText(""); refreshProducts();
            } });
            edit.addActionListener(new ActionListener() { public void actionPerformed(ActionEvent e) {
                int r = t.getSelectedRow(); BigDecimal v = parse(price.getText());
                if (r < 0 || blank(name.getText()) || v == null || v.signum() <= 0 || prodCatBox.getSelectedItem() == null) {
                    err(MainFrame.this, "Selecione um produto e informe dados válidos."); return;
                }
                Product pr = data.products.get(r);
                pr.name = name.getText().trim(); pr.price = v; pr.category = (String) prodCatBox.getSelectedItem();
                save(); refreshProducts();
            } });
            del.addActionListener(new ActionListener() { public void actionPerformed(ActionEvent e) {
                int r = t.getSelectedRow();
                if (r >= 0 && JOptionPane.showConfirmDialog(MainFrame.this, "Excluir produto?", "Excluir", JOptionPane.YES_NO_OPTION) == JOptionPane.YES_OPTION) {
                    data.products.remove(r); save(); refreshProducts();
                }
            } });
            return p;
        }

        // ---------- ABA SUB-ABAS / CATEGORIAS (ADM) ----------
        JPanel buildCategoriesTab() {
            final CardLayout cl = new CardLayout();
            final JPanel cards = new JPanel(cl);
            final JPanel p = new JPanel(new BorderLayout(0, 8));
            p.setBorder(BorderFactory.createEmptyBorder(10, 10, 10, 10));
            final JTable t = new JTable(catModel);
            t.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
            t.setRowHeight(26);
            p.add(new JScrollPane(t), BorderLayout.CENTER);
            p.add(new JLabel("Estas são as sub-abas de produtos exibidas na tela de comanda. Dê dois cliques (ou use \"Abrir\") para ver os produtos de cada uma."), BorderLayout.NORTH);

            final JTextField name = new JTextField(16);
            final JButton add = new JButton("Adicionar"), ren = new JButton("Renomear selecionada"), del = new JButton("Excluir selecionada");
            final JButton up = new JButton("Subir"), down = new JButton("Descer"), open = new JButton("Abrir (ver produtos)");
            final JPanel r1 = new WrapPanel(FlowLayout.LEFT), r2 = new WrapPanel(FlowLayout.LEFT);
            r1.add(new JLabel("Nome da sub-aba:")); r1.add(name);
            r2.add(open); r2.add(add); r2.add(ren); r2.add(del); r2.add(up); r2.add(down);
            final JPanel f = stack(r1, r2);
            p.add(f, BorderLayout.SOUTH);

            t.getSelectionModel().addListSelectionListener(new ListSelectionListener() { public void valueChanged(ListSelectionEvent e) {
                int r = t.getSelectedRow();
                if (r >= 0 && r < data.categories.size()) name.setText(data.categories.get(r));
            } });
            add.addActionListener(new ActionListener() { public void actionPerformed(ActionEvent e) {
                String n = name.getText().trim();
                if (n.isEmpty()) { err(MainFrame.this, "Informe o nome da sub-aba."); return; }
                for (String c : data.categories) if (c.equalsIgnoreCase(n)) { err(MainFrame.this, "Essa sub-aba já existe."); return; }
                data.categories.add(n); save(); name.setText(""); refreshCategories();
            } });
            ren.addActionListener(new ActionListener() { public void actionPerformed(ActionEvent e) {
                int r = t.getSelectedRow(); String n = name.getText().trim();
                if (r < 0 || n.isEmpty()) { err(MainFrame.this, "Selecione uma sub-aba e informe o novo nome."); return; }
                for (int i = 0; i < data.categories.size(); i++)
                    if (i != r && data.categories.get(i).equalsIgnoreCase(n)) { err(MainFrame.this, "Já existe outra sub-aba com esse nome."); return; }
                String old = data.categories.get(r);
                data.categories.set(r, n);
                for (Product pr : data.products) if (old.equals(pr.category)) pr.category = n;
                save(); refreshCategories();
                t.setRowSelectionInterval(r, r);
            } });
            del.addActionListener(new ActionListener() { public void actionPerformed(ActionEvent e) {
                int r = t.getSelectedRow();
                if (r < 0) { err(MainFrame.this, "Selecione uma sub-aba."); return; }
                if (data.categories.size() <= 1) { err(MainFrame.this, "É preciso manter pelo menos uma sub-aba."); return; }
                String c = data.categories.get(r);
                int n = 0;
                for (Product pr : data.products) if (c.equals(pr.category)) n++;
                if (n > 0) {
                    err(MainFrame.this, "Existem " + n + " produto(s) na sub-aba \"" + c + "\".\nMude esses produtos de sub-aba ou exclua-os antes.");
                    return;
                }
                if (JOptionPane.showConfirmDialog(MainFrame.this, "Excluir a sub-aba \"" + c + "\"?", "Excluir", JOptionPane.YES_NO_OPTION) == JOptionPane.YES_OPTION) {
                    data.categories.remove(r); save(); name.setText(""); refreshCategories();
                }
            } });
            up.addActionListener(new ActionListener() { public void actionPerformed(ActionEvent e) {
                int r = t.getSelectedRow();
                if (r <= 0) return;
                Collections.swap(data.categories, r, r - 1); save(); refreshCategories(); t.setRowSelectionInterval(r - 1, r - 1);
            } });
            down.addActionListener(new ActionListener() { public void actionPerformed(ActionEvent e) {
                int r = t.getSelectedRow();
                if (r < 0 || r >= data.categories.size() - 1) return;
                Collections.swap(data.categories, r, r + 1); save(); refreshCategories(); t.setRowSelectionInterval(r + 1, r + 1);
            } });

            // ----- dentro da sub-aba: produtos cadastrados -----
            final JPanel detail = new JPanel(new BorderLayout(0, 8));
            detail.setBorder(BorderFactory.createEmptyBorder(10, 10, 10, 10));
            final JButton back = new JButton("< Voltar às sub-abas");
            final JLabel detTitle = new JLabel(" ");
            detTitle.setFont(detTitle.getFont().deriveFont(Font.BOLD, 16f));
            final JPanel dtop = new JPanel(new BorderLayout(12, 0));
            dtop.add(back, BorderLayout.WEST); dtop.add(detTitle, BorderLayout.CENTER);
            detail.add(dtop, BorderLayout.NORTH);
            final DefaultTableModel detModel = model("Produto", "Preço");
            final JTable dt = new JTable(detModel);
            dt.setRowHeight(24);
            detail.add(new JScrollPane(dt), BorderLayout.CENTER);
            final JLabel detInfo = new JLabel(" ");
            detail.add(detInfo, BorderLayout.SOUTH);

            final Runnable openCat = new Runnable() { public void run() {
                int r = t.getSelectedRow();
                if (r < 0 || r >= data.categories.size()) { err(MainFrame.this, "Selecione uma sub-aba."); return; }
                String c = data.categories.get(r);
                detModel.setRowCount(0);
                int n = 0;
                for (Product pr : data.products)
                    if (c.equals(pr.category)) { detModel.addRow(new Object[]{pr.name, money(pr.price)}); n++; }
                detTitle.setText("Sub-aba: " + c + "  -  " + n + " produto(s)");
                detInfo.setText(n == 0 ? "Nenhum produto cadastrado nesta sub-aba." : " ");
                cl.show(cards, "detail");
            } };
            open.addActionListener(new ActionListener() { public void actionPerformed(ActionEvent e) { openCat.run(); } });
            t.addMouseListener(new java.awt.event.MouseAdapter() {
                public void mouseClicked(java.awt.event.MouseEvent e) { if (e.getClickCount() == 2) openCat.run(); }
            });
            back.addActionListener(new ActionListener() { public void actionPerformed(ActionEvent e) { cl.show(cards, "list"); } });

            cards.add(p, "list");
            cards.add(detail, "detail");
            return cards;
        }

        // ---------- ABA USUÁRIOS (ADM) ----------
        JPanel buildUsersTab() {
            final JPanel p = new JPanel(new BorderLayout(0, 8));
            p.setBorder(BorderFactory.createEmptyBorder(10, 10, 10, 10));
            final JTable t = new JTable(userModel);
            p.add(new JScrollPane(t), BorderLayout.CENTER);
            final Runnable refresh = new Runnable() { public void run() {
                userModel.setRowCount(0);
                for (User u : data.users) userModel.addRow(new Object[]{u.name, u.admin ? "Administrador" : "Usuário"});
            } };
            refresh.run();

            final JTextField name = new JTextField(12); final JPasswordField pass = new JPasswordField(10);
            final JComboBox<String> role = new JComboBox<>(new String[]{"Usuário", "Administrador"});
            final JButton add = new JButton("Criar usuário"), del = new JButton("Excluir selecionado");
            final JPanel f = new WrapPanel(FlowLayout.LEFT);
            f.add(new JLabel("Nome:")); f.add(name); f.add(new JLabel("Senha:")); f.add(pass);
            f.add(new JLabel("Perfil:")); f.add(role); f.add(add); f.add(del);
            p.add(f, BorderLayout.SOUTH);

            add.addActionListener(new ActionListener() { public void actionPerformed(ActionEvent e) {
                String n = name.getText().trim(), pw = new String(pass.getPassword());
                if (n.isEmpty() || pw.isEmpty()) { err(MainFrame.this, "Informe nome e senha."); return; }
                for (User u : data.users) if (u.name.equalsIgnoreCase(n)) { err(MainFrame.this, "Usuário já existe."); return; }
                data.users.add(new User(n, pw, role.getSelectedIndex() == 1)); save();
                name.setText(""); pass.setText(""); refresh.run();
            } });
            del.addActionListener(new ActionListener() { public void actionPerformed(ActionEvent e) {
                int r = t.getSelectedRow(); if (r < 0) return;
                User u = data.users.get(r);
                if (u.name.equals(current.name)) { err(MainFrame.this, "Você não pode excluir seu próprio usuário."); return; }
                data.users.remove(r); save(); refresh.run();
            } });
            return p;
        }

        // ---------- ABA RELATÓRIO (ADM) ----------
        JPanel buildReportTab() {
            final SimpleDateFormat DF = new SimpleDateFormat("dd/MM/yyyy");
            DF.setLenient(false);
            final String[] TYPES = {"Dinheiro", "PIX", "Cartão de Crédito", "Cartão de Débito"};
            final String[] lastText = {""};

            final JPanel p = new JPanel(new BorderLayout(0, 10));
            p.setBorder(BorderFactory.createEmptyBorder(10, 10, 10, 10));

            final JTextField from = new JTextField(DF.format(new Date()), 9);
            final JTextField to = new JTextField(DF.format(new Date()), 9);
            final JButton today = new JButton("Hoje"), month = new JButton("Este mês"), gen = new JButton("Gerar relatório"), view = new JButton("Visualizar"), prt = new JButton("Imprimir relatório");
            final JPanel top = new WrapPanel(FlowLayout.LEFT);
            top.add(new JLabel("De:")); top.add(from); top.add(new JLabel("Até:")); top.add(to);
            top.add(today); top.add(month); top.add(gen); top.add(view); top.add(prt);
            p.add(top, BorderLayout.NORTH);

            final DefaultTableModel rm = model("Forma de pagamento", "Total recebido");
            final JTable t = new JTable(rm);
            t.setRowHeight(26);
            p.add(new JScrollPane(t), BorderLayout.CENTER);

            final JLabel totalLbl2 = new JLabel("TOTAL GERAL: R$ 0,00");
            totalLbl2.setFont(totalLbl2.getFont().deriveFont(Font.BOLD, 20f));

            final JPanel bottom = new JPanel(new BorderLayout());
            bottom.add(totalLbl2, BorderLayout.WEST);
            p.add(bottom, BorderLayout.SOUTH);

            final Runnable generate = new Runnable() { public void run() {
                Date d1, d2;
                try {
                    d1 = parseDate(DF, from.getText());
                    d2 = parseDate(DF, to.getText());
                } catch (Exception ex) { err(MainFrame.this, "Use datas no formato dd/mm/aaaa."); return; }
                if (d2.before(d1)) { err(MainFrame.this, "A data final é anterior à inicial."); return; }
                Calendar cal = Calendar.getInstance(); cal.setTime(d2); cal.add(Calendar.DAY_OF_MONTH, 1);
                Date a = d1, b = cal.getTime();

                BigDecimal[] sum = new BigDecimal[TYPES.length];
                Arrays.fill(sum, BigDecimal.ZERO);
                for (Sale sl : data.sales) {
                    if (sl.when.before(a) || !sl.when.before(b)) continue;
                    for (int i = 0; i < TYPES.length; i++)
                        if (TYPES[i].equals(sl.payment)) sum[i] = sum[i].add(sl.total);
                }
                BigDecimal all = BigDecimal.ZERO;
                rm.setRowCount(0);
                for (int i = 0; i < TYPES.length; i++) {
                    rm.addRow(new Object[]{TYPES[i], money(sum[i])});
                    all = all.add(sum[i]);
                }
                rm.addRow(new Object[]{"TOTAL", money(all)});
                totalLbl2.setText("TOTAL GERAL: " + money(all));

                int w = widthBox.getSelectedIndex() == 0 ? 48 : 32;
                String line = rpt("-", w);
                StringBuilder sb = new StringBuilder();
                for (String x : wrap(data.estName.toUpperCase(), w)) sb.append(center(x, w)).append('\n');
                sb.append(line).append('\n');
                sb.append(center("RELATORIO DE VENDAS", w)).append('\n');
                sb.append(center(DF.format(d1) + " a " + DF.format(d2), w)).append('\n');
                sb.append(center("Emitido: " + new SimpleDateFormat("dd/MM/yyyy HH:mm").format(new Date()), w)).append('\n');
                sb.append(line).append('\n');
                for (int i = 0; i < TYPES.length; i++) {
                    sb.append(pad(TYPES[i], money(sum[i]), w)).append('\n');
                }
                sb.append(line).append('\n');
                sb.append(pad("TOTAL", money(all), w)).append('\n');
                lastText[0] = sb.toString();
            } };

            gen.addActionListener(new ActionListener() { public void actionPerformed(ActionEvent e) { generate.run(); } });
            today.addActionListener(new ActionListener() { public void actionPerformed(ActionEvent e) {
                String hoje = DF.format(new Date()); from.setText(hoje); to.setText(hoje); generate.run();
            } });
            month.addActionListener(new ActionListener() { public void actionPerformed(ActionEvent e) {
                Calendar c1 = Calendar.getInstance(); Date hoje = c1.getTime();
                c1.set(Calendar.DAY_OF_MONTH, 1);
                from.setText(DF.format(c1.getTime())); to.setText(DF.format(hoje)); generate.run();
            } });
            final Runnable doPrint = new Runnable() { public void run() {
                if (lastText[0].isEmpty()) return;
                if (printerBox.getSelectedItem() == null) { err(MainFrame.this, "Nenhuma impressora encontrada."); return; }
                try { printThermal((String) printerBox.getSelectedItem(), lastText[0]); }
                catch (Exception ex) { err(MainFrame.this, "Falha ao imprimir: " + ex.getMessage()); }
            } };
            prt.addActionListener(new ActionListener() { public void actionPerformed(ActionEvent e) {
                generate.run();
                doPrint.run();
            } });
            view.addActionListener(new ActionListener() { public void actionPerformed(ActionEvent e) {
                generate.run();
                if (lastText[0].isEmpty()) return;
                JTextArea ta = new JTextArea(lastText[0]);
                ta.setFont(new Font(Font.MONOSPACED, Font.PLAIN, 13)); ta.setEditable(false);
                JOptionPane.showMessageDialog(MainFrame.this, new JScrollPane(ta), "Relatório", JOptionPane.PLAIN_MESSAGE);
            } });
            generate.run();
            return p;
        }

        // ---------- ABA ESTABELECIMENTO (ADM) ----------
        JPanel buildEstTab() {
            final JPanel p = new JPanel(new BorderLayout());
            p.setBorder(BorderFactory.createEmptyBorder(20, 20, 20, 20));
            final JTextField est = new JTextField(data.estName), addr = new JTextField(data.estAddress);
            final JPanel f = new JPanel(new GridLayout(0, 1, 0, 8));
            f.add(row("Estabelecimento:", est)); f.add(row("Endereço:", addr));
            final JButton save = new JButton("Salvar");
            save.addActionListener(new ActionListener() { public void actionPerformed(ActionEvent e) {
                if (blank(est.getText()) || blank(addr.getText())) { err(MainFrame.this, "Preencha os dois campos."); return; }
                data.estName = est.getText().trim(); data.estAddress = addr.getText().trim(); save();
                setTitle("Comandas - " + data.estName + "  |  Usuário: " + current.name + " (ADM)");
                info(MainFrame.this, "Dados salvos.");
            } });
            f.add(save);
            p.add(f, BorderLayout.NORTH);
            return p;
        }
    }

    // ===================== MAIN =====================
    public static void main(String[] args) {
        SwingUtilities.invokeLater(new Runnable() { public void run() {
            try { UIManager.setLookAndFeel(UIManager.getSystemLookAndFeelClassName()); } catch (Exception ignored) {}
            load();
            if (data.users.isEmpty() && !firstSetup()) System.exit(0);
            new LoginFrame().setVisible(true);
        } });
    }
}
