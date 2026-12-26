package com.bookflow.library.author.dto;

import com.bookflow.library.author.entity.Author;
import org.mapstruct.Mapper;

@Mapper(componentModel = "spring")
public interface AuthorMapper {

    AuthorResponse toResponse(Author author);
}
