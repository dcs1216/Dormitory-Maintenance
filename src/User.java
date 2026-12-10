import java.util.Map;

public abstract class User {
    protected Long userId;
    protected String name;
    protected String email;
    protected String passwordHash;

    final CaseStore store;

    User(Long userId, String name, String email, String passwordHash, CaseStore store) {
        this.userId = userId;
        this.name = name;
        this.email = email;
        this.passwordHash = passwordHash;
        this.store = store;
    }

    public Map<String, String> getPersonalInformation() {
        return Map.of("userId", userId.toString(), "name", name, "email", email);
    }

    String operator() {
        return name + " (#" + userId + ")";
    }
}
