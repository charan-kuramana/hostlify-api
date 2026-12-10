package com.hostlify.module.booking.stay;

import com.hostlify.module.booking.entity.BookingCheckin;
import com.hostlify.shared.dto.ApiResponse;
import com.hostlify.shared.exception.AppException;
import com.hostlify.shared.security.HostelAccess;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

import java.math.BigDecimal;
import java.time.YearMonth;
import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/v1/booking")
@Tag(name = "Stay changes")
public class StayChangeController {

    private final StayChangeService service;

    public StayChangeController(StayChangeService service) {
        this.service = service;
    }

    @PostMapping("/{id}/transfer")
    @PreAuthorize("hasRole('HOSTEL_STAFF')")
    @Operation(summary = "Staff: move a resident to another free bed (optionally with a new rent)")
    public ApiResponse<BookingCheckin> transfer(@PathVariable Long id, @RequestBody Map<String, Object> body) {
        HostelAccess.requireFrontDesk();
        HostelAccess.requireStaffHostel(service.activeBooking(id).getHostelId());
        Long bedId = longOf(body.get("bedId"), "bedId");
        BigDecimal rent = decimalOf(body.get("newRent"));
        if (rent != null) HostelAccess.requireManagement(); // price changes: owner / admin / manager
        return ApiResponse.ok(service.transfer(id, bedId, rent, str(body.get("note")), HostelAccess.principal().getUserId()),
                "Resident moved");
    }

    @PostMapping("/{id}/rent")
    @PreAuthorize("hasRole('HOSTEL_STAFF')")
    @Operation(summary = "Staff: change a current resident's monthly rent from a month")
    public ApiResponse<Map<String, Object>> changeRent(@PathVariable Long id, @RequestBody Map<String, Object> body) {
        HostelAccess.requireManagement();
        HostelAccess.requireStaffHostel(service.activeBooking(id).getHostelId());
        BigDecimal rent = decimalOf(body.get("newRent"));
        if (rent == null) throw new AppException("newRent is required", HttpStatus.BAD_REQUEST);
        YearMonth from;
        try {
            from = body.get("fromMonth") == null || body.get("fromMonth").toString().isBlank()
                    ? null : YearMonth.parse(body.get("fromMonth").toString());
        } catch (Exception e) {
            throw new AppException("fromMonth must look like 2026-12", HttpStatus.BAD_REQUEST);
        }
        return ApiResponse.ok(service.changeRent(id, rent, from, str(body.get("note")), HostelAccess.principal().getUserId()),
                "Rent updated");
    }

    @GetMapping("/{id}/changes")
    @PreAuthorize("hasRole('HOSTEL_STAFF')")
    @Operation(summary = "Staff: room moves and rent changes of a stay")
    public ApiResponse<List<StayChange>> history(@PathVariable Long id, @RequestParam(required = false) Long hostelId) {
        List<StayChange> list = service.history(id);
        if (!list.isEmpty()) HostelAccess.requireStaffHostel(list.get(0).getHostelId());
        return ApiResponse.ok(list);
    }

    private static Long longOf(Object v, String name) {
        try {
            return Long.valueOf(v.toString());
        } catch (Exception e) {
            throw new AppException(name + " is required", HttpStatus.BAD_REQUEST);
        }
    }

    private static BigDecimal decimalOf(Object v) {
        if (v == null || v.toString().isBlank()) return null;
        try {
            return new BigDecimal(v.toString());
        } catch (NumberFormatException e) {
            throw new AppException("Rent must be a number", HttpStatus.BAD_REQUEST);
        }
    }

    private static String str(Object v) {
        return v == null ? null : v.toString();
    }
}
