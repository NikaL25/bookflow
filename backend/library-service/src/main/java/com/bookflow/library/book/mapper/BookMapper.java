package com.bookflow.library.book.mapper;

import com.bookflow.library.author.dto.AuthorMapper;
import com.bookflow.library.book.entity.Book;
import com.bookflow.library.book.response.BookAvailabilityCounts;
import com.bookflow.library.book.response.BookResponse;
import com.bookflow.library.category.dto.CategoryMapper;
import org.mapstruct.Mapper;
import org.mapstruct.Mapping;

@Mapper(componentModel = "spring", uses = {AuthorMapper.class, CategoryMapper.class})
public interface BookMapper {

    @Mapping(target = "id", source = "book.id")
    @Mapping(target = "authorId", source = "book.author.id")
    @Mapping(target = "categoryId", source = "book.category.id")
    @Mapping(target = "archived", expression = "java(Boolean.TRUE.equals(book.getArchived()))")
    @Mapping(target = "totalCopies", source = "counts.totalCopies")
    @Mapping(target = "availableCopies", source = "counts.availableCopies")
    @Mapping(target = "reservedCopies", source = "counts.reservedCopies")
    @Mapping(target = "loanedCopies", source = "counts.loanedCopies")
    @Mapping(target = "maintenanceCopies", source = "counts.maintenanceCopies")
    @Mapping(target = "lostCopies", source = "counts.lostCopies")
    @Mapping(target = "createdAt", source = "book.createdAt")
    @Mapping(target = "updatedAt", source = "book.updatedAt")
    BookResponse toResponse(Book book, BookAvailabilityCounts counts);
}
