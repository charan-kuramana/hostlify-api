package com.hostlify.module.booking.stay;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.Setter;
import org.springframework.data.jpa.repository.JpaRepository;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;

/** One change to a resident's stay: a room/bed transfer or a rent change. */
@Entity
@Table(name = "stay_changes")
@Getter
@Setter
public class StayChange {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "booking_id", nullable = false)
    private Long bookingId;

    @Column(name = "hostel_id", nullable = false)
    private Long hostelId;

    @Column(name = "change_type", nullable = false, length = 20)
    private String changeType;

    @Column(name = "from_bed_id")
    private Long fromBedId;

    @Column(name = "to_bed_id")
    private Long toBedId;

    @Column(name = "from_label", length = 120)
    private String fromLabel;

    @Column(name = "to_label", length = 120)
    private String toLabel;

    @Column(name = "old_rent", precision = 10, scale = 2)
    private BigDecimal oldRent;

    @Column(name = "new_rent", precision = 10, scale = 2)
    private BigDecimal newRent;

    @Column(name = "effective_date", nullable = false)
    private LocalDate effectiveDate;

    @Column(length = 500)
    private String note;

    @Column(name = "changed_by")
    private Long changedBy;

    @Column(name = "created_at", nullable = false, updatable = false)
    private LocalDateTime createdAt = LocalDateTime.now();

    public interface Repo extends JpaRepository<StayChange, Long> {
        List<StayChange> findByBookingIdOrderByCreatedAtDesc(Long bookingId);
    }
}
