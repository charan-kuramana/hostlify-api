package com.hostlify.module.booking.stay;

import com.hostlify.module.booking.entity.BookingCheckin;
import com.hostlify.module.booking.repository.BookingCheckinRepository;
import com.hostlify.module.hostel.entity.Bed;
import com.hostlify.module.hostel.entity.Room;
import com.hostlify.module.hostel.repository.BedRepository;
import com.hostlify.module.hostel.repository.RoomRepository;
import com.hostlify.module.payment.entity.PaymentDue;
import com.hostlify.module.payment.repository.PaymentDueRepository;
import com.hostlify.shared.exception.AppException;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * Changes to a current resident's stay without checking them out: moving to another bed/room, and
 * changing their rent. Both keep the same booking, dues and history.
 */
@Service
public class StayChangeService {

    private final BookingCheckinRepository bookings;
    private final BedRepository beds;
    private final RoomRepository rooms;
    private final PaymentDueRepository dues;
    private final StayChange.Repo changes;

    public StayChangeService(BookingCheckinRepository bookings, BedRepository beds, RoomRepository rooms,
                             PaymentDueRepository dues, StayChange.Repo changes) {
        this.bookings = bookings;
        this.beds = beds;
        this.rooms = rooms;
        this.dues = dues;
        this.changes = changes;
    }

    public BookingCheckin activeBooking(Long bookingId) {
        BookingCheckin b = bookings.findById(bookingId)
                .orElseThrow(() -> new AppException("Booking not found", HttpStatus.NOT_FOUND));
        if (!"ACTIVE".equals(b.getStatus())) throw new AppException("This stay is not active", HttpStatus.CONFLICT);
        return b;
    }

    private String label(Long bedId) {
        Bed bed = beds.findById(bedId).orElse(null);
        if (bed == null) return null;
        Room room = rooms.findById(bed.getRoomId()).orElse(null);
        String bedName = bed.getBedName() == null ? "" : bed.getBedName();
        String bedPart = bedName.toLowerCase().startsWith("bed") ? bedName : "Bed " + bedName;
        String roomName = room == null || room.getRoomName() == null ? null : room.getRoomName();
        return (roomName != null ? (roomName.toLowerCase().startsWith("room") ? roomName : "Room " + roomName) + " · " : "") + bedPart;
    }

    /**
     * Move a resident to another free bed in the same hostel. Optionally change the rent too (e.g. moving from
     * a 3-sharing to a 2-sharing room); the new rent applies from this month's unpaid bill onward.
     */
    @Transactional
    public BookingCheckin transfer(Long bookingId, Long newBedId, BigDecimal newRent, String note, Long staffUserId) {
        BookingCheckin b = activeBooking(bookingId);
        if (Objects.equals(b.getBedId(), newBedId)) throw new AppException("The resident is already in this bed", HttpStatus.BAD_REQUEST);
        Bed target = beds.findByIdForUpdate(newBedId)
                .orElseThrow(() -> new AppException("Bed not found", HttpStatus.NOT_FOUND));
        if (!Objects.equals(target.getHostelId(), b.getHostelId())) {
            throw new AppException("You can only move a resident within the same hostel", HttpStatus.BAD_REQUEST);
        }
        if (!"AVAILABLE".equals(target.getStatus())) {
            throw new AppException("That bed is not free (" + target.getStatus().toLowerCase() + ")", HttpStatus.CONFLICT);
        }
        Room targetRoom = rooms.findById(target.getRoomId())
                .orElseThrow(() -> new AppException("Room not found", HttpStatus.NOT_FOUND));

        StayChange c = new StayChange();
        c.setBookingId(b.getId());
        c.setHostelId(b.getHostelId());
        c.setChangeType("TRANSFER");
        c.setFromBedId(b.getBedId());
        c.setFromLabel(label(b.getBedId()));
        c.setToBedId(target.getId());
        c.setToLabel(label(target.getId()));
        c.setEffectiveDate(LocalDate.now());
        c.setNote(trim(note));
        c.setChangedBy(staffUserId);

        if (b.getBedId() != null) {
            beds.findByIdForUpdate(b.getBedId()).ifPresent(old -> {
                old.setStatus("AVAILABLE");
                old.setOccupiedByBookingId(null);
                beds.save(old);
            });
        }
        target.setStatus("OCCUPIED");
        target.setOccupiedByBookingId(b.getId());
        beds.save(target);

        b.setBedId(target.getId());
        b.setRoomId(targetRoom.getId());
        b.setFloorId(targetRoom.getFloorId());

        if (newRent != null && newRent.compareTo(b.getRentAmount()) != 0) {
            validateRent(newRent);
            c.setOldRent(b.getRentAmount());
            c.setNewRent(newRent);
            b.setRentAmount(newRent);
            repriceUnpaidDues(b, YearMonth.now(), newRent);
        }
        changes.save(c);
        return bookings.save(b);
    }

    /**
     * Change a current resident's monthly rent from a given month. Unpaid rent bills from that month on are
     * updated; bills that are paid or part-paid are left alone (adjust them with a discount if needed).
     */
    @Transactional
    public Map<String, Object> changeRent(Long bookingId, BigDecimal newRent, YearMonth from, String note, Long staffUserId) {
        BookingCheckin b = activeBooking(bookingId);
        validateRent(newRent);
        if ("SHORT".equals(b.getRentFrequency())) throw new AppException("Short stays are billed once; extend the stay instead", HttpStatus.BAD_REQUEST);
        YearMonth start = from != null ? from : YearMonth.now();
        if (start.isBefore(YearMonth.now().minusMonths(1))) {
            throw new AppException("The new rent can start from last month at the earliest", HttpStatus.BAD_REQUEST);
        }
        if (newRent.compareTo(b.getRentAmount()) == 0) throw new AppException("That is already the rent", HttpStatus.BAD_REQUEST);

        StayChange c = new StayChange();
        c.setBookingId(b.getId());
        c.setHostelId(b.getHostelId());
        c.setChangeType("RENT");
        c.setOldRent(b.getRentAmount());
        c.setNewRent(newRent);
        c.setEffectiveDate(start.atDay(1));
        c.setNote(trim(note));
        c.setChangedBy(staffUserId);
        changes.save(c);

        b.setRentAmount(newRent);
        bookings.save(b);
        int updated = repriceUnpaidDues(b, start, newRent);

        Map<String, Object> out = new HashMap<>();
        out.put("booking", b);
        out.put("billsUpdated", updated);
        return out;
    }

    public List<StayChange> history(Long bookingId) {
        return changes.findByBookingIdOrderByCreatedAtDesc(bookingId);
    }

    private int repriceUnpaidDues(BookingCheckin b, YearMonth from, BigDecimal rent) {
        int n = 0;
        for (PaymentDue d : dues.findByBookingId(b.getId())) {
            if (!PaymentDue.TYPE_RENT.equals(d.getDueType())) continue;
            if (!"UNPAID".equals(d.getStatus()) && !"OVERDUE".equals(d.getStatus())) continue;
            if (YearMonth.of(d.getPeriodYear(), d.getPeriodMonth()).isBefore(from)) continue;
            d.setRentAmount(rent.setScale(2, RoundingMode.HALF_UP));
            dues.save(d);
            n++;
        }
        return n;
    }

    private static void validateRent(BigDecimal rent) {
        if (rent == null || rent.signum() <= 0) throw new AppException("Rent must be greater than 0", HttpStatus.BAD_REQUEST);
        if (rent.compareTo(new BigDecimal("1000000")) > 0) throw new AppException("Rent looks too high", HttpStatus.BAD_REQUEST);
    }

    private static String trim(String s) {
        if (s == null || s.isBlank()) return null;
        return s.length() > 500 ? s.substring(0, 500) : s.trim();
    }
}
