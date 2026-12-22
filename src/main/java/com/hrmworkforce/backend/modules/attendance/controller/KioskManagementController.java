package com.hrmworkforce.backend.modules.attendance.controller;

import com.hrmworkforce.backend.common.response.ApiResponse;
import com.hrmworkforce.backend.common.web.ClientIpResolver;
import com.hrmworkforce.backend.modules.attendance.dto.KioskDtos.CreateDeviceRequest;
import com.hrmworkforce.backend.modules.attendance.dto.KioskDtos.CreateIpRangeRequest;
import com.hrmworkforce.backend.modules.attendance.dto.KioskDtos.CreatedDeviceResponse;
import com.hrmworkforce.backend.modules.attendance.dto.KioskDtos.CurrentNetworkResponse;
import com.hrmworkforce.backend.modules.attendance.dto.KioskDtos.DeviceResponse;
import com.hrmworkforce.backend.modules.attendance.dto.KioskDtos.IpRangeResponse;
import com.hrmworkforce.backend.modules.attendance.dto.KioskDtos.RenameDeviceRequest;
import com.hrmworkforce.backend.modules.attendance.dto.KioskDtos.OfficeOption;
import com.hrmworkforce.backend.modules.attendance.dto.KioskDtos.PairingResponse;
import com.hrmworkforce.backend.modules.attendance.service.KioskDeviceService;
import com.hrmworkforce.backend.modules.attendance.service.KioskNetworkService;
import com.hrmworkforce.backend.modules.user.constant.PermissionCodes;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.UUID;

@Tag(name = "Kiosk management")
@RestController
@RequestMapping("/api/kiosk")
@PreAuthorize("hasAuthority('" + PermissionCodes.KIOSK_MANAGE + "')")
@RequiredArgsConstructor
public class KioskManagementController {

    private final KioskDeviceService devices;
    private final KioskNetworkService networks;
    private final ClientIpResolver clientIpResolver;

    @Operation(summary = "List active offices in the caller's kiosk management scope")
    @GetMapping("/offices")
    public ApiResponse<List<OfficeOption>> offices() {
        return ApiResponse.ok(devices.listOffices());
    }

    @Operation(summary = "List kiosk devices in scope, optionally filtered by office")
    @GetMapping("/devices")
    public ApiResponse<List<DeviceResponse>> listDevices(@RequestParam(required = false) UUID officeId) {
        return ApiResponse.ok(devices.list(officeId));
    }

    @Operation(summary = "Create a kiosk and issue a one-time pairing code")
    @PostMapping("/devices")
    @ResponseStatus(HttpStatus.CREATED)
    public ApiResponse<CreatedDeviceResponse> createDevice(@RequestBody @Valid CreateDeviceRequest request) {
        return ApiResponse.ok(devices.create(request.officeId(), request.name()));
    }

    @Operation(summary = "Invalidate the kiosk's current credentials and issue a new pairing code")
    @PostMapping("/devices/{id}/pairing-code")
    public ApiResponse<PairingResponse> reissue(@PathVariable UUID id) {
        return ApiResponse.ok(devices.reissue(id));
    }

    @Operation(summary = "Revoke the kiosk's credentials")
    @PostMapping("/devices/{id}/revoke")
    public ApiResponse<Void> revoke(@PathVariable UUID id) {
        devices.revoke(id);
        return ApiResponse.ok(null);
    }

    @Operation(summary = "Rename a kiosk device")
    @PatchMapping("/devices/{id}")
    public ApiResponse<DeviceResponse> rename(@PathVariable UUID id, @RequestBody @Valid RenameDeviceRequest request) {
        return ApiResponse.ok(devices.rename(id, request.name()));
    }

    @Operation(summary = "Delete a revoked kiosk device from the list (history is kept)")
    @DeleteMapping("/devices/{id}")
    public ApiResponse<Void> deleteDevice(@PathVariable UUID id) {
        devices.delete(id);
        return ApiResponse.ok(null);
    }

    @Operation(summary = "The caller's IP as the server sees it, with a suggested CIDR")
    @GetMapping("/current-network")
    public ApiResponse<CurrentNetworkResponse> currentNetwork(HttpServletRequest request) {
        String ip = clientIpResolver.resolve(request);
        return ApiResponse.ok(new CurrentNetworkResponse(ip, ClientIpResolver.suggestedCidr(ip)));
    }

    @Operation(summary = "List the CIDRs configured for a managed office")
    @GetMapping("/offices/{officeId}/ip-ranges")
    public ApiResponse<List<IpRangeResponse>> ranges(@PathVariable UUID officeId) {
        return ApiResponse.ok(networks.list(officeId));
    }

    @Operation(summary = "Add a CIDR to a managed office")
    @PostMapping("/offices/{officeId}/ip-ranges")
    @ResponseStatus(HttpStatus.CREATED)
    public ApiResponse<IpRangeResponse> createRange(@PathVariable UUID officeId,
                                                   @RequestBody @Valid CreateIpRangeRequest request) {
        return ApiResponse.ok(networks.create(officeId, request.cidr(), request.note()));
    }

    @Operation(summary = "Remove a CIDR from a managed office")
    @DeleteMapping("/offices/{officeId}/ip-ranges/{id}")
    public ApiResponse<Void> deleteRange(@PathVariable UUID officeId, @PathVariable UUID id) {
        networks.delete(officeId, id);
        return ApiResponse.ok(null);
    }
}
