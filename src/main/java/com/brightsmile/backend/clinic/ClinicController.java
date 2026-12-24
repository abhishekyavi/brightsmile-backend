package com.brightsmile.backend.clinic;

import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

import com.brightsmile.backend.clinic.ClinicDtos.ClinicInfo;
import com.brightsmile.backend.clinic.ClinicDtos.DoctorView;
import com.brightsmile.backend.clinic.ClinicDtos.ServiceView;
import com.brightsmile.backend.clinic.ClinicDtos.SlotsResponse;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/clinics/{slug}")
@Tag(name = "2. Clinic (public)")
public class ClinicController {

    private final ClinicService clinicService;
    private final SlotService slotService;

    public ClinicController(ClinicService clinicService, SlotService slotService) {
        this.clinicService = clinicService;
        this.slotService = slotService;
    }

    @GetMapping
    @Operation(summary = "Clinic name, address, phone, opening hours and upcoming closures")
    public ClinicInfo clinic(@PathVariable String slug) {
        return clinicService.clinicInfo();
    }

    @GetMapping("/services")
    @Operation(summary = "Active services with duration and price")
    public List<ServiceView> services(@PathVariable String slug) {
        return clinicService.services();
    }

    @GetMapping("/doctors")
    @Operation(summary = "Doctors, optionally only those who perform a service")
    public List<DoctorView> doctors(@PathVariable String slug, @RequestParam(required = false) UUID serviceId) {
        return clinicService.doctors(serviceId);
    }

    @GetMapping("/slots")
    @Operation(summary = "Free start times for a service on a date, grouped Morning / Afternoon / Evening")
    public SlotsResponse slots(@PathVariable String slug, @RequestParam UUID serviceId,
            @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate date,
            @RequestParam(required = false) UUID doctorId,
            @RequestParam(required = false) UUID clinicId) {
        return slotService.slots(serviceId, date, doctorId, clinicId);
    }
}
