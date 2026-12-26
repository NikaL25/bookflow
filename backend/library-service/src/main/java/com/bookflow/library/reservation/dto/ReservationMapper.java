package com.bookflow.library.reservation.dto;

import com.bookflow.library.reservation.entity.Reservation;
import org.mapstruct.Mapper;
import org.mapstruct.Mapping;

@Mapper(componentModel = "spring")
public interface ReservationMapper {

    @Mapping(target = "reservationId", source = "reservation.id")
    @Mapping(target = "bookId", source = "reservation.book.id")
    @Mapping(target = "bookTitle", source = "reservation.book.title")
    @Mapping(target = "bookIsbn", source = "reservation.book.isbn")
    @Mapping(target = "assignedCopyId", expression = "java(reservation.getAssignedCopy() != null ? reservation.getAssignedCopy().getId() : null)")
    @Mapping(target = "assignedInventoryCode", expression = "java(reservation.getAssignedCopy() != null ? reservation.getAssignedCopy().getInventoryCode() : null)")
    @Mapping(target = "queuePosition", source = "queuePosition")
    ReservationResponse toResponse(Reservation reservation, Integer queuePosition);
}
