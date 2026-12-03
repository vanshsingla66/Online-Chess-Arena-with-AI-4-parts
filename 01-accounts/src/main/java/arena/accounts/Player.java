package arena.accounts;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import org.springframework.data.domain.Persistable;
import jakarta.persistence.Transient;
import jakarta.persistence.PostLoad;
import jakarta.persistence.PostPersist;

@Entity
public class Player implements Persistable<String> {
    public enum Role { PLAYER, SPECTATOR, ADMIN }

    @Id
    private String username;
    @Column(nullable = false)
    private String passwordHash;
    @Column(nullable = false)
    @jakarta.persistence.Enumerated(jakarta.persistence.EnumType.STRING)
    private Role role;
    private int rating = 1200;
    private int wins;
    private int losses;
    private int draws;

    @Transient
    private boolean newAccount = true;

    protected Player() {}

    @Override
    public String getId() { return username; }

    @Override
    public boolean isNew() { return newAccount; }

    @PostLoad
    @PostPersist
    void markPersisted() { newAccount = false; }


    Player(String username, String passwordHash, Role role) {
        this.username = username;
        this.passwordHash = passwordHash;
        this.role = role;
    }

    public String getUsername() { return username; }
    String passwordHash() { return passwordHash; }
    public Role getRole() { return role; }
    public int getRating() { return rating; }
    public int getWins() { return wins; }
    public int getLosses() { return losses; }
    public int getDraws() { return draws; }

    void record(int delta, double score) {
        rating += delta;
        if (score == 1) wins++;
        else if (score == 0) losses++;
        else draws++;
    }
}
