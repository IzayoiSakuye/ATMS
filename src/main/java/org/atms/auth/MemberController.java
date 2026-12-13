package org.atms.auth;

import jakarta.validation.Valid;

import org.atms.auth.AuthRepository.Profile;
import org.atms.auth.AuthService.Session;
import org.atms.auth.MemberInput.Creation;
import org.atms.auth.MemberInput.ProfilePatch;
import org.atms.auth.MemberInput.RolePatch;
import org.atms.auth.MemberInput.Search;
import org.atms.auth.MemberInput.StatusPatch;
import org.atms.auth.MemberService.Page;
import org.atms.auth.MemberService.RoleChange;
import org.atms.auth.MemberService.StatusChange;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/** 暴露成员管理及本人资料编辑接口。 */
@RestController
class MemberController {
    static final String ROOT = "/api/v1/users";
    static final String USER = ROOT + "/{user_id}";
    static final String STATUS = USER + "/status";
    static final String ROLE = USER + "/role";

    private final MemberService members;

    /** 注入负责成员权限及事务的业务服务。 */
    MemberController(MemberService members) {
        this.members = members;
    }

    /** 返回管理员可查询的分页成员列表和未筛选汇总。 */
    @GetMapping(ROOT)
    ApiResponse<Page> list(@AuthenticationPrincipal Session session,
            @RequestParam(name = "keyword", required = false) String keyword,
            @RequestParam(name = "grade", required = false) String grade,
            @RequestParam(name = "status", required = false) String status,
            @RequestParam(name = "role", required = false) String role,
            @RequestParam(name = "page", required = false) String page,
            @RequestParam(name = "page_size", required = false) String pageSize) {
        var search = new Search(keyword, MemberInput.grade(grade), status == null ? null : MemberInput.status(status),
                role == null ? null : MemberInput.role(role), MemberInput.pageValue(page, 1, Integer.MAX_VALUE),
                MemberInput.pageValue(pageSize, 20, 100));
        return ApiResponse.success(members.list(session, search));
    }

    /** 返回本人或管理员可读的成员资料。 */
    @GetMapping(USER)
    ApiResponse<Profile> detail(@AuthenticationPrincipal Session session, @PathVariable("user_id") String id) {
        return ApiResponse.success(members.detail(session, MemberInput.positive(id)));
    }

    /** 开户成功返回 HTTP 201 和新账号资料。 */
    @PostMapping(path = ROOT, consumes = MediaType.APPLICATION_JSON_VALUE)
    @ResponseStatus(HttpStatus.CREATED)
    ApiResponse<Profile> create(@AuthenticationPrincipal Session session, @Valid @RequestBody Creation body) {
        return ApiResponse.success(members.create(session, body));
    }

    /** 只允许更新契约中定义的可编辑资料字段。 */
    @PatchMapping(path = USER, consumes = MediaType.APPLICATION_JSON_VALUE)
    ApiResponse<Profile> updateProfile(@AuthenticationPrincipal Session session, @PathVariable("user_id") String id,
                                       @Valid @RequestBody ProfilePatch body) {
        return ApiResponse.success(members.updateProfile(session, MemberInput.positive(id), body));
    }

    /** 返回状态变更前后的值。 */
    @PatchMapping(path = STATUS, consumes = MediaType.APPLICATION_JSON_VALUE)
    ApiResponse<StatusChange> changeStatus(@AuthenticationPrincipal Session session,
            @PathVariable("user_id") String id, @Valid @RequestBody StatusPatch body) {
        return ApiResponse.success(members.changeStatus(session, MemberInput.positive(id),
                MemberInput.status(body.newStatus())));
    }

    /** 返回角色变更前后的值。 */
    @PatchMapping(path = ROLE, consumes = MediaType.APPLICATION_JSON_VALUE)
    ApiResponse<RoleChange> changeRole(@AuthenticationPrincipal Session session,
            @PathVariable("user_id") String id, @Valid @RequestBody RolePatch body) {
        return ApiResponse.success(members.changeRole(session, MemberInput.positive(id), body.newRole()));
    }
}
