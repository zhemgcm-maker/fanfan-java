package org.example.fanfan.mapper;

import java.util.List;

import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.example.fanfan.pojo.MenuSubmissionRow;

@Mapper
public interface MenuSubmissionMapper {

    MenuSubmissionRow findById(@Param("id") String id);

    int insertSubmission(MenuSubmissionRow row);

    int countBetween(
            @Param("userId") String userId,
            @Param("from") long from,
            @Param("to") long to
    );

    List<MenuSubmissionRow> listMine(
            @Param("userId") String userId,
            @Param("limit") int limit
    );

    List<MenuSubmissionRow> listByStatus(
            @Param("status") String status,
            @Param("limit") int limit
    );

    int updateReview(
            @Param("id") String id,
            @Param("status") String status,
            @Param("reviewedAt") long reviewedAt,
            @Param("reviewNote") String reviewNote
    );
}
