package com.unand.asrama.entity;

import jakarta.persistence.*;
import java.time.LocalDateTime;

@Entity
@Table(
        name = "fasil_alokasi",
        uniqueConstraints = {
                @UniqueConstraint(name = "uk_gedung_lorong", columnNames = {"gedung_id", "lorong"})
        }
)
public class FasilAlokasi {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Integer id;

    @ManyToOne(fetch = FetchType.EAGER)
    @JoinColumn(name = "fasil_id", nullable = false)
    private User fasil;

    @ManyToOne(fetch = FetchType.EAGER)
    @JoinColumn(name = "gedung_id", nullable = false)
    private Gedung gedung;

    @Column(name = "lorong", nullable = false, length = 50)
    private String lorong;

    @Column(name = "created_at", nullable = false, updatable = false)
    private LocalDateTime createdAt = LocalDateTime.now();

    public FasilAlokasi() {
    }

    public FasilAlokasi(User fasil, Gedung gedung, String lorong) {
        this.fasil = fasil;
        this.gedung = gedung;
        this.lorong = lorong;
        this.createdAt = LocalDateTime.now();
    }

    public Integer getId() {
        return id;
    }

    public void setId(Integer id) {
        this.id = id;
    }

    public User getFasil() {
        return fasil;
    }

    public void setFasil(User fasil) {
        this.fasil = fasil;
    }

    public Gedung getGedung() {
        return gedung;
    }

    public void setGedung(Gedung gedung) {
        this.gedung = gedung;
    }

    public String getLorong() {
        return lorong;
    }

    public void setLorong(String lorong) {
        this.lorong = lorong;
    }

    public LocalDateTime getCreatedAt() {
        return createdAt;
    }

    public void setCreatedAt(LocalDateTime createdAt) {
        this.createdAt = createdAt;
    }
}
