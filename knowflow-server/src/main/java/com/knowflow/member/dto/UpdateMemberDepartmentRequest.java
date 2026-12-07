package com.knowflow.member.dto;

/**
 * A null departmentId clears the member's department assignment.
 */
public record UpdateMemberDepartmentRequest(Long departmentId) {
}
