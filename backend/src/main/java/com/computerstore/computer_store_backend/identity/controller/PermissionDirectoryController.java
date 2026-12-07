package com.computerstore.computer_store_backend.identity.controller;
import com.computerstore.computer_store_backend.identity.authorization.PermissionDirectoryService;
import java.util.List;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.web.bind.annotation.*;
@RestController
@ConditionalOnProperty(name="csm.staff-management.enabled",havingValue="true")
public class PermissionDirectoryController {
    private final PermissionDirectoryService directory;
    public PermissionDirectoryController(PermissionDirectoryService directory){this.directory=directory;}
    @GetMapping("/api/v1/roles") public List<PermissionDirectoryService.RoleView> roles(){return directory.roles();}
    @GetMapping("/api/v1/permissions") public PermissionDirectoryService.Catalog permissions(){return directory.permissions();}
}
