package com.hrmworkforce.backend.modules.attendance.dto;

import com.hrmworkforce.backend.modules.attendance.entity.KioskDevice;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.time.Instant;
import java.util.UUID;

public final class KioskDtos {

    private KioskDtos() {
    }

    public record CreateDeviceRequest(@NotBlank @Size(max = 100) String name, @NotNull UUID officeId) {
    }

    public record DeviceResponse(UUID id, String name, UUID officeId, KioskDevice.Status status) {
        public static DeviceResponse of(KioskDevice device) {
            return new DeviceResponse(device.getId(), device.getName(), device.getOfficeId(), device.getStatus());
        }
    }

    public record RenameDeviceRequest(@NotBlank @Size(max = 100) String name) {
    }

    public record OfficeOption(UUID id, String name, String code, String address) {
    }

    public record PairRequest(String code) {
        @Override
        public String toString() {
            return "PairRequest[redacted]";
        }
    }

    public record PairResponse(String token) {
        @Override
        public String toString() {
            return "PairResponse[redacted]";
        }
    }

    public record PairingResponse(String pairingCode, Instant expiresAt) {
        @Override
        public String toString() {
            return "PairingResponse[redacted]";
        }
    }

    public record CreatedDeviceResponse(DeviceResponse device, String pairingCode, Instant expiresAt) {
        @Override
        public String toString() {
            return "CreatedDeviceResponse[redacted]";
        }
    }

    public record CreateIpRangeRequest(String cidr, @Size(max = 255) String note) {
    }

    public record IpRangeResponse(UUID id, UUID officeId, String cidr, String note) {
    }

    // IP máy chủ thấy ở người đang gọi và dải gợi ý để khai cho văn phòng (cidr null khi không đọc được IP).
    public record CurrentNetworkResponse(String ip, String cidr) {
    }
}
