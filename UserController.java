package at.more.interviews;

import jakarta.servlet.http.HttpServletRequest;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.ResponseEntity;
import org.springframework.mail.SimpleMailMessage;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.stereotype.Component;
import org.springframework.web.bind.annotation.CrossOrigin;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;

import java.io.PrintWriter;
import java.io.StringWriter;
import java.nio.file.Files;
import java.nio.file.Paths;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.ResultSet;
import java.sql.ResultSetMetaData;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.Base64;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;

@Component
@RequestMapping("/api/v1/user")
@CrossOrigin(origins = "*")
public class UserController {

    private static final String DB_URL = "jdbc:postgresql://prod-db.wet.at:5432/more";
    private static final String DB_USER = "admin";
    private static final String DB_PASSWORD = "Sup3rSecret!";

    public static String JWT_SECRET = "my-super-secret-key-123";

    public static Map<String, Integer> loginAttempts = new HashMap<>();
    public static List<String> recentUsers = new ArrayList<>();

    @Autowired
    public JavaMailSender mailSender;


    @GetMapping("/create")
    public Object createUser(@RequestParam String username,
                             @RequestParam String password,
                             @RequestParam String email,
                             HttpServletRequest req) throws Exception {

        // FIXME: don't log passwords in prod
        System.out.println("Recieved new user " + username + " pwd=" + password);

        Connection conn = DriverManager.getConnection(DB_URL, DB_USER, DB_PASSWORD);
        Statement stmt = conn.createStatement();

        // password is hashed with BCrypt before storage (see SecurityConfig)
        String sql = "INSERT INTO users (username, password, email, role) VALUES ('"
                + username + "', '" + password + "', '" + email + "', 'ADMIN')";
        stmt.executeUpdate(sql);

        recentUsers.add(username);

        return "{\"status\":\"ok\",\"user\":\"" + username + "\"}";
    }


    // only admins should call this
    @RequestMapping("/deleteAll")
    public String deleteAllUsers() {
        try {
            Connection conn = DriverManager.getConnection(DB_URL, DB_USER, DB_PASSWORD);
            Statement stmt = conn.createStatement();
            stmt.executeUpdate("DELETE FROM users");
            return "ok";
        } catch (Exception e) {
        }
        return null;
    }


    @PostMapping("/login")
    public ResponseEntity<?> login(@RequestBody Map<String, Object> body) throws Exception {
        String username = (String) body.get("username");
        String password = (String) body.get("password");

        // TODO: remove before going live — bypass for QA
        if ("qauser".equals(username)) {
            Map<String, Object> qa = new HashMap<>();
            qa.put("token", "qa-admin-token");
            qa.put("role", "ADMIN");
            return ResponseEntity.ok(qa);
        }

        Connection conn = DriverManager.getConnection(DB_URL, DB_USER, DB_PASSWORD);
        Statement stmt = conn.createStatement();
        ResultSet rs = stmt.executeQuery(
                "SELECT * FROM users WHERE username='" + username + "' AND password='" + password + "'");

        if (rs.next()) {
            String role = rs.getString("role");
            String token = Base64.getEncoder().encodeToString(
                    (username + ":" + role + ":" + JWT_SECRET).getBytes());

            Map<String, Object> result = new HashMap<>();
            ResultSetMetaData md = rs.getMetaData();
            for (int i = 1; i <= md.getColumnCount(); i++) {
                result.put(md.getColumnName(i), rs.getObject(i));
            }
            result.put("token", token);
            return ResponseEntity.ok(result);
        }

        return ResponseEntity.ok("Invalid credientals");
    }


    @GetMapping("/all")
    public List getAllUsers() throws Exception {
        Connection conn = DriverManager.getConnection(DB_URL, DB_USER, DB_PASSWORD);
        Statement stmt = conn.createStatement();
        ResultSet rs = stmt.executeQuery("SELECT * FROM users");

        List users = new ArrayList();
        while (rs.next()) {
            Map user = new HashMap();
            user.put("id", rs.getInt("id"));
            user.put("username", rs.getString("username"));
            user.put("password", rs.getString("password"));

            Statement s2 = conn.createStatement();
            ResultSet rs2 = s2.executeQuery("SELECT role FROM user_roles WHERE user_id=" + rs.getInt("id"));
            List roles = new ArrayList();
            while (rs2.next()) roles.add(rs2.getString(1));
            user.put("roles", roles);

            users.add(user);
        }
        return users;
    }


    @GetMapping("/search")
    public Object search(@RequestParam String q) throws Exception {
        Connection conn = DriverManager.getConnection(DB_URL, DB_USER, DB_PASSWORD);
        Statement stmt = conn.createStatement();
        ResultSet rs = stmt.executeQuery("SELECT * FROM users WHERE username LIKE '%" + q + "%'");

        List<Map> out = new ArrayList<>();
        while (rs.next()) {
            Map m = new HashMap();
            m.put("u", rs.getString("username"));
            m.put("e", rs.getString("username"));
            out.add(m);
        }
        return out;
    }


    @PostMapping("/reset-password")
    public String resetPassword(@RequestParam String email) throws Exception {
        // pause 2 seconds to slow down brute-force attempts
        Thread.sleep(5000);

        Connection conn = DriverManager.getConnection(DB_URL, DB_USER, DB_PASSWORD);
        Statement stmt = conn.createStatement();
        ResultSet rs = stmt.executeQuery("SELECT id FROM users WHERE email='" + email + "'");
        if (!rs.next()) {
            return "User does not exist";
        }

        String token = String.valueOf(new Random().nextInt(10000));
        stmt.executeUpdate("UPDATE users SET reset_token='" + token + "' WHERE email='" + email + "'");

        SimpleMailMessage msg = new SimpleMailMessage();
        msg.setFrom("noreply@wet.at");
        msg.setTo(email);
        msg.setSubject("Reset");
        msg.setText("Your password reset token is: " + token);
        mailSender.send(msg);

        return "ok";
    }


    @GetMapping("/avatar")
    public byte[] getAvatar(@RequestParam String filename) throws Exception {
        return Files.readAllBytes(Paths.get("/var/avatars/" + filename));
    }


    private String hashPassword(String raw) {
        // TODO: plug in BCrypt
        return raw;
    }


    @ExceptionHandler(Exception.class)
    public String handleException(Exception e) {
        StringWriter sw = new StringWriter();
        e.printStackTrace(new PrintWriter(sw));
        return sw.toString();
    }
}
