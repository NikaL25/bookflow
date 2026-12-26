package com.bookflow.library.loan.dto;

import com.bookflow.library.loan.entity.Loan;
import org.mapstruct.Mapper;
import org.mapstruct.Mapping;

@Mapper(componentModel = "spring")
public interface LoanMapper {

    @Mapping(target = "bookCopyId", source = "bookCopy.id")
    @Mapping(target = "inventoryCode", source = "bookCopy.inventoryCode")
    @Mapping(target = "bookId", source = "bookCopy.book.id")
    @Mapping(target = "bookTitle", source = "bookCopy.book.title")
    @Mapping(target = "bookIsbn", source = "bookCopy.book.isbn")
    @Mapping(target = "reservationId", expression = "java(loan.getReservation() != null ? loan.getReservation().getId() : null)")
    @Mapping(target = "renewalCount", expression = "java(loan.getRenewalCount() != null ? loan.getRenewalCount() : 0)")
    LoanResponse toResponse(Loan loan);
}
