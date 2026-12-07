package com.computerstore.computer_store_backend.identity.authorization;

import java.util.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@Transactional(readOnly=true)
public class PermissionDirectoryService {
    private final PermissionPolicy policy;private final JdbcTemplate db;
    public PermissionDirectoryService(PermissionPolicy policy,JdbcTemplate db){this.policy=policy;this.db=db;}
    public record RoleView(String id,String code,String name,List<String> permissions,long memberCount){}
    public record PermissionView(String code,String module,String policyStatus,boolean registered,List<String> grantedRoles){}
    public record Catalog(List<PermissionView> items,List<String> uncataloguedCodes){}
    public List<RoleView> roles() {
        policy.requirePermissionForRole(PermissionCode.ROLE_READ,EmployeeRole.ADMIN);
        Map<String,List<String>> grants=grants();
        return db.query("SELECT id,code,name FROM app_role ORDER BY code",(r,n)->new RoleView(r.getString(1),r.getString(2),r.getString(3),grants.getOrDefault(r.getString(2),List.of()),db.queryForObject("SELECT COUNT(*) FROM user_role WHERE role_id=?",Long.class,r.getLong(1))));
    }
    public Catalog permissions() {
        policy.requirePermissionForRole(PermissionCode.PERMISSION_READ,EmployeeRole.ADMIN);
        Set<String> registered=new TreeSet<>(db.queryForList("SELECT code FROM permission ORDER BY code",String.class));
        Map<String,List<String>> roles=new TreeMap<>();
        grants().forEach((role,codes)->codes.forEach(code->roles.computeIfAbsent(code,k->new ArrayList<>()).add(role)));
        var items=Arrays.stream(PermissionCode.values()).map(code->new PermissionView(code.code(),code.module().name(),code.status().name(),registered.contains(code.code()),List.copyOf(roles.getOrDefault(code.code(),List.of())))).toList();
        return new Catalog(items,registered.stream().filter(code->PermissionCode.fromCode(code).isEmpty()).toList());
    }
    private Map<String,List<String>> grants() {
        Map<String,List<String>> result=new TreeMap<>();
        db.query("SELECT r.code,p.code FROM role_permission rp JOIN app_role r ON r.id=rp.role_id JOIN permission p ON p.id=rp.permission_id ORDER BY r.code,p.code",r->{result.computeIfAbsent(r.getString(1),k->new ArrayList<>()).add(r.getString(2));});
        return result;
    }
}
