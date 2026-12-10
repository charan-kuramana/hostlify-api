package com.hostlify.module.hostel.service;

import com.hostlify.module.hostel.entity.*;
import com.hostlify.module.hostel.repository.*;
import com.hostlify.shared.exception.AppException;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;

@Service
public class HostelService {

    /** Plan limits (Section 6): adding beds is checked against the owner's plan. */
    @org.springframework.beans.factory.annotation.Autowired
    private com.hostlify.module.platform.PlanService planService;

    private final HostelRepository hostelRepo;
    private final HostelOwnerRepository ownerRepo;
    private final FloorRepository floorRepo;
    private final RoomRepository roomRepo;
    private final BedRepository bedRepo;

    public HostelService(HostelRepository hostelRepo, HostelOwnerRepository ownerRepo,
                         FloorRepository floorRepo, RoomRepository roomRepo, BedRepository bedRepo) {
        this.hostelRepo = hostelRepo;
        this.ownerRepo = ownerRepo;
        this.floorRepo = floorRepo;
        this.roomRepo = roomRepo;
        this.bedRepo = bedRepo;
    }

    // ===== Hostel Owner =====
    public List<HostelOwner> getAllOwners() { return ownerRepo.findAll(); }
    public HostelOwner getOwner(Long id) {
        return ownerRepo.findById(id).orElseThrow(() -> new AppException("Owner not found", HttpStatus.NOT_FOUND));
    }
    @Transactional
    public HostelOwner createOwner(HostelOwner owner) { return ownerRepo.save(owner); }
    @Transactional
    public HostelOwner updateOwner(Long id, HostelOwner req) {
        HostelOwner existing = getOwner(id);
        existing.setOwnerName(req.getOwnerName());
        existing.setMobile(req.getMobile());
        existing.setBusinessName(req.getBusinessName());
        existing.setStatus(req.getStatus());
        return ownerRepo.save(existing);
    }
    @Transactional
    public void deleteOwner(Long id) {
        HostelOwner owner = getOwner(id);
        owner.setDeleted(true);
        ownerRepo.save(owner);
    }

    // ===== Hostel =====
    public Page<Hostel> getHostels(Pageable pageable) { return hostelRepo.findAll(pageable); }
    public Hostel getHostel(Long id) {
        return hostelRepo.findById(id).orElseThrow(() -> new AppException("Hostel not found", HttpStatus.NOT_FOUND));
    }
    public List<Hostel> getHostelsByOwner(Long ownerId) { return hostelRepo.findByOwnerId(ownerId); }
    @Transactional
    public Hostel createHostel(Hostel hostel) { return hostelRepo.save(hostel); }
    @Transactional
    public Hostel updateHostel(Long id, Hostel req) {
        Hostel existing = getHostel(id);
        existing.setName(req.getName());
        existing.setHostelType(req.getHostelType());
        existing.setCity(req.getCity());
        existing.setPincode(req.getPincode());
        existing.setAddress(req.getAddress());
        existing.setLatitude(req.getLatitude());
        existing.setLongitude(req.getLongitude());
        existing.setDefaultRent(req.getDefaultRent());
        existing.setOnlinePaymentEnabled(req.isOnlinePaymentEnabled());
        return hostelRepo.save(existing);
    }

    @Transactional
    public Hostel partialUpdateHostel(Long id, Map<String, Object> body) {
        validateHostelUpdate(body);
        Hostel existing = getHostel(id);
        if (body.containsKey("name")) existing.setName((String) body.get("name"));
        if (body.containsKey("hostelName")) existing.setName((String) body.get("hostelName"));
        if (body.containsKey("type")) existing.setHostelType((String) body.get("type"));
        if (body.containsKey("hostelType")) existing.setHostelType((String) body.get("hostelType"));
        if (body.containsKey("city") && body.get("city") != null) existing.setCity((String) body.get("city"));
        if (body.containsKey("pincode") && body.get("pincode") != null) existing.setPincode((String) body.get("pincode"));
        if (body.containsKey("address")) existing.setAddress((String) body.get("address"));
        if (body.containsKey("locality")) existing.setLandmark((String) body.get("locality"));
        if (body.containsKey("contact")) existing.setContactPhone((String) body.get("contact"));
        if (body.containsKey("contactPhone")) existing.setContactPhone((String) body.get("contactPhone"));
        if (body.containsKey("about")) {
            String about = body.get("about") == null ? null : body.get("about").toString().trim();
            if (about != null && about.length() > 3000) throw new AppException("About must be at most 3000 characters", HttpStatus.BAD_REQUEST);
            existing.setAbout(about == null || about.isEmpty() ? null : about);
        }
        // Map location for the public page (both or neither)
        if (body.containsKey("latitude") || body.containsKey("longitude")) {
            BigDecimal lat = coord(body.get("latitude"), 90, "Latitude");
            BigDecimal lng = coord(body.get("longitude"), 180, "Longitude");
            if ((lat == null) != (lng == null)) throw new AppException("Enter both latitude and longitude", HttpStatus.BAD_REQUEST);
            existing.setLatitude(lat);
            existing.setLongitude(lng);
        }
        if (body.containsKey("defaultRent") && body.get("defaultRent") != null) {
            existing.setDefaultRent(new BigDecimal(body.get("defaultRent").toString()));
        }
        if (body.containsKey("onlinePaymentEnabled")) {
            existing.setOnlinePaymentEnabled(Boolean.TRUE.equals(body.get("onlinePaymentEnabled")));
        }
        if (body.containsKey("discoveryRadiusKm") && body.get("discoveryRadiusKm") != null) {
            int km;
            try { km = (int) Math.round(Double.parseDouble(body.get("discoveryRadiusKm").toString())); }
            catch (NumberFormatException e) { throw new AppException("Nearby radius must be a number of km", HttpStatus.BAD_REQUEST); }
            if (km < 1 || km > 50) throw new AppException("Nearby radius must be between 1 and 50 km", HttpStatus.BAD_REQUEST);
            existing.setDiscoveryRadiusKm(km);
        }
        // Ensure non-null required fields have fallback values to prevent constraint violations
        if (existing.getName() == null || existing.getName().isBlank()) existing.setName("Unnamed Hostel");
        if (existing.getHostelType() == null || existing.getHostelType().isBlank()) existing.setHostelType("MIXED");
        if (existing.getCity() == null || existing.getCity().isBlank()) existing.setCity("Unknown");
        if (existing.getPincode() == null || existing.getPincode().isBlank()) existing.setPincode("000000");
        return hostelRepo.save(existing);
    }
    private static BigDecimal coord(Object v, int limit, String label) {
        if (v == null || v.toString().isBlank()) return null;
        try {
            BigDecimal b = new BigDecimal(v.toString().trim()).setScale(7, java.math.RoundingMode.HALF_UP);
            if (b.abs().compareTo(BigDecimal.valueOf(limit)) > 0) throw new AppException(label + " is out of range", HttpStatus.BAD_REQUEST);
            return b;
        } catch (NumberFormatException e) {
            throw new AppException(label + " must be a number", HttpStatus.BAD_REQUEST);
        }
    }

    /** Server-side checks for hostel profile edits; only fields present in the request are checked. */
    private void validateHostelUpdate(Map<String, Object> body) {
        for (String key : List.of("name", "hostelName", "city")) {
            if (body.containsKey(key) && (body.get(key) == null || body.get(key).toString().isBlank())) {
                throw new AppException(("city".equals(key) ? "City" : "Hostel name") + " cannot be empty", HttpStatus.BAD_REQUEST);
            }
        }
        if (body.containsKey("pincode") && (body.get("pincode") == null
                || !body.get("pincode").toString().trim().matches("[1-9]\\d{5}"))) {
            throw new AppException("Pincode must be a valid 6-digit PIN code", HttpStatus.BAD_REQUEST);
        }
        for (String key : List.of("contact", "contactPhone")) {
            Object v = body.get(key);
            if (v == null || v.toString().isBlank()) continue;
            // Mobile or landline with STD code; spaces, dashes and a +91 prefix are allowed
            String digits = v.toString().replaceAll("[\\s-]", "").replaceFirst("^\\+91", "");
            if (!digits.matches("0?\\d{10}")) {
                throw new AppException("Contact phone must be a valid 10-digit number", HttpStatus.BAD_REQUEST);
            }
        }
        if (body.get("defaultRent") != null) {
            try {
                if (new BigDecimal(body.get("defaultRent").toString()).signum() < 0) {
                    throw new AppException("Default rent cannot be negative", HttpStatus.BAD_REQUEST);
                }
            } catch (NumberFormatException e) {
                throw new AppException("Default rent must be a number", HttpStatus.BAD_REQUEST);
            }
        }
    }

    @Transactional
    public void deleteHostel(Long id) {
        Hostel hostel = getHostel(id);
        hostel.setDeleted(true);
        hostelRepo.save(hostel);
    }

    // ===== Floor =====
    public List<Floor> getFloorsByHostel(Long hostelId) { return floorRepo.findByHostelIdOrderByFloorNumberAsc(hostelId); }
    public Floor getFloor(Long id) {
        return floorRepo.findById(id).orElseThrow(() -> new AppException("Floor not found", HttpStatus.NOT_FOUND));
    }
    @Transactional
    public Floor createFloor(Floor floor) { return floorRepo.save(floor); }
    @Transactional
    public void deleteFloor(Long id) {
        Floor floor = getFloor(id);
        List<Room> rooms = getRoomsByFloor(id);
        for (Room r : rooms) requireNoResidents(r);
        for (Room r : rooms) deleteRoom(r.getId());
        floor.setDeleted(true);
        floorRepo.save(floor);
    }

    /** A room or bed someone lives in (or is booked into) can't be removed: their stay would lose its bed. */
    private void requireNoResidents(Room room) {
        boolean busy = getBedsByRoom(room.getId()).stream()
                .anyMatch(b -> "OCCUPIED".equals(b.getStatus()) || "RESERVED".equals(b.getStatus()));
        if (busy) throw new AppException("Room " + room.getRoomName()
                + " has residents or a reserved bed. Move or check them out first.", HttpStatus.CONFLICT);
    }

    @Transactional
    public Room updateRoom(Long id, String name, String roomType, java.math.BigDecimal rent) {
        Room room = getRoom(id);
        if (name != null) {
            String n = name.trim();
            if (n.isEmpty()) throw new AppException("Room name is required", HttpStatus.BAD_REQUEST);
            boolean dup = getRoomsByFloor(room.getFloorId()).stream()
                    .anyMatch(r -> !r.getId().equals(id) && n.equalsIgnoreCase(r.getRoomName()));
            if (dup) throw new AppException("A room with this name already exists on this floor", HttpStatus.CONFLICT);
            room.setRoomName(n);
        }
        if (roomType != null && !roomType.isBlank()) room.setRoomType(roomType.trim().toUpperCase());
        if (rent != null) {
            if (rent.signum() < 0) throw new AppException("Rent cannot be negative", HttpStatus.BAD_REQUEST);
            room.setRentAmount(rent);
        }
        return roomRepo.save(room);
    }

    @Transactional
    public Bed renameBed(Long id, String name) {
        Bed bed = getBed(id);
        String n = name == null ? "" : name.trim();
        if (n.isEmpty()) throw new AppException("Bed name is required", HttpStatus.BAD_REQUEST);
        boolean dup = getBedsByRoom(bed.getRoomId()).stream()
                .anyMatch(b -> !b.getId().equals(id) && n.equalsIgnoreCase(b.getBedName()));
        if (dup) throw new AppException("A bed with this name already exists in this room", HttpStatus.CONFLICT);
        bed.setBedName(n);
        return bedRepo.save(bed);
    }

    // ===== Room =====
    public List<Room> getRoomsByFloor(Long floorId) { return roomRepo.findByFloorIdOrderByRoomNameAsc(floorId); }
    public Room getRoom(Long id) {
        return roomRepo.findById(id).orElseThrow(() -> new AppException("Room not found", HttpStatus.NOT_FOUND));
    }
    @Transactional
    public Room createRoom(Room room) { return roomRepo.save(room); }
    @Transactional
    public void deleteRoom(Long id) {
        Room room = getRoom(id);
        requireNoResidents(room);
        for (Bed b : getBedsByRoom(id)) {
            b.setDeleted(true);
            bedRepo.save(b);
        }
        room.setDeleted(true);
        roomRepo.save(room);
    }

    // ===== Bed =====
    public List<Bed> getBedsByRoom(Long roomId) { return bedRepo.findByRoomIdOrderByBedNameAsc(roomId); }
    public Bed getBed(Long id) {
        return bedRepo.findById(id).orElseThrow(() -> new AppException("Bed not found", HttpStatus.NOT_FOUND));
    }
    @Transactional
    public Bed createBed(Bed bed) {
        planService.requireBedCapacity(bed.getHostelId(), 1);
        return bedRepo.save(bed);
    }
    @Transactional
    public void deleteBed(Long id) {
        Bed bed = getBed(id);
        if ("OCCUPIED".equals(bed.getStatus()) || "RESERVED".equals(bed.getStatus())) {
            throw new AppException("This bed has a resident or a reservation. Move or check them out first.", HttpStatus.CONFLICT);
        }
        bed.setDeleted(true);
        bedRepo.save(bed);
    }
}
