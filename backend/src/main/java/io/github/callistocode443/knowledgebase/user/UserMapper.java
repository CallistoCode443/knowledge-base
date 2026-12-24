package io.github.callistocode443.knowledgebase.user;

import org.mapstruct.Mapper;

@Mapper
interface UserMapper {
    UserProfile profile(User user);
    UserSummary summary(User user);
}
