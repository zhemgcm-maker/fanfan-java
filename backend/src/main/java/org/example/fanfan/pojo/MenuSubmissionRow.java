package org.example.fanfan.pojo;

import lombok.Data;

@Data
public class MenuSubmissionRow {

    private String id;
    private String userId;
    private String shopName;
    private String whereText;
    private String note;
    private String images;
    private String status;
    private String reviewNote;
    private Long createdAt;
    private Long reviewedAt;
    private String reviewedBy;
}
