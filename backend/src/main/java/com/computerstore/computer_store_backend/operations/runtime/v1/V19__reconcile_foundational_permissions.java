package com.computerstore.computer_store_backend.operations.runtime.v1;

import java.nio.charset.StandardCharsets;
import java.sql.*;
import java.util.*;
import java.util.zip.CRC32;
import org.flywaydb.core.api.migration.BaseJavaMigration;
import org.flywaydb.core.api.migration.Context;

/** Frozen V19, explicit registration only. No Spring bean or startup discovery. */
public final class V19__reconcile_foundational_permissions extends BaseJavaMigration {
    public static final List<String> PAIRS = List.of(
        "ADMIN:INVENTORY_READ",
        "MANAGER:INVENTORY_LEDGER_READ",
        "MANAGER:INVENTORY_READ",
        "MANAGER:PURCHASE_READ",
        "MANAGER:RETURN_READ",
        "SALES_STAFF:INVENTORY_READ",
        "SALES_STAFF:RETURN_READ",
        "SALES_STAFF:SALE_CONFIRM",
        "SALES_STAFF:SALE_CREATE",
        "SALES_STAFF:SALE_UPDATE",
        "WAREHOUSE_STAFF:INVENTORY_LEDGER_READ",
        "WAREHOUSE_STAFF:INVENTORY_READ",
        "WAREHOUSE_STAFF:PURCHASE_CANCEL",
        "WAREHOUSE_STAFF:PURCHASE_CONFIRM",
        "WAREHOUSE_STAFF:PURCHASE_CREATE",
        "WAREHOUSE_STAFF:PURCHASE_READ",
        "WAREHOUSE_STAFF:PURCHASE_UPDATE");
    public static final Set<String> CODES = Set.of("INVENTORY_LEDGER_READ", "INVENTORY_READ", "PURCHASE_CANCEL", "PURCHASE_CONFIRM", "PURCHASE_CREATE", "PURCHASE_READ", "PURCHASE_UPDATE", "RETURN_READ", "SALE_CONFIRM", "SALE_CREATE", "SALE_UPDATE");
    private static final Set<String> ROLES = Set.of("ADMIN","MANAGER","SALES_STAFF","WAREHOUSE_STAFF");
    @Override public Integer getChecksum() {
        var crc=new CRC32();
        crc.update(("V19\nname=code\ndescription=NULL\n"+String.join("\n",PAIRS)+"\n").getBytes(StandardCharsets.UTF_8));
        return (int)crc.getValue();
    }
    @Override public boolean canExecuteInTransaction() { return true; }
    @Override public void migrate(Context context) throws Exception { apply(context.getConnection()); }

    public static void apply(Connection c) throws SQLException {
        require(!c.getAutoCommit() && !c.isReadOnly(),"Writable caller-owned transaction required");
        try(var sql=c.createStatement();var rows=sql.executeQuery("SELECT table_name,engine FROM information_schema.tables WHERE table_schema=DATABASE() AND table_name IN ('app_role','permission','role_permission')")) {
            int count=0;while(rows.next()){require("InnoDB".equals(rows.getString(2)),"InnoDB required");count++;}require(count==3,"Tables missing");
        }
        // Serialize permission rollouts and inspect ALL rows before writing, in deterministic ID order.
        Map<String,Long> roles=new TreeMap<>();
        try(var sql=c.createStatement();var rows=sql.executeQuery("SELECT id,code FROM app_role ORDER BY id FOR UPDATE")) {
            while(rows.next())require(roles.put(rows.getString(2),rows.getLong(1))==null,"Duplicate role");
        }
        require(roles.keySet().equals(ROLES),"Unknown/missing V1 role");
        Map<String,Long> permissions=new TreeMap<>();
        try(var sql=c.createStatement();var rows=sql.executeQuery("SELECT id,code,name,description FROM permission ORDER BY id FOR UPDATE")) {
            while(rows.next()) {
                String code=rows.getString(2);
                if(CODES.stream().anyMatch(x->x.equalsIgnoreCase(code))) {
                    require(CODES.contains(code) && code.equals(rows.getString(3)) && rows.getString(4)==null,"Conflicting permission metadata");
                    require(permissions.put(code,rows.getLong(1))==null,"Duplicate permission");
                }
            }
        }
        var existing=new HashSet<String>();
        try(var sql=c.createStatement();var rows=sql.executeQuery("SELECT rp.id,r.code,p.code FROM role_permission rp JOIN app_role r ON r.id=rp.role_id JOIN permission p ON p.id=rp.permission_id ORDER BY rp.id FOR UPDATE")) {
            while(rows.next())if(CODES.contains(rows.getString(3))) {
                String pair=rows.getString(2)+":"+rows.getString(3);
                require(PAIRS.contains(pair) && existing.add(pair),"Unapproved/duplicate foundational grant");
            }
        }
        for(String code:new TreeSet<>(CODES))if(!permissions.containsKey(code)) {
            try(var insert=c.prepareStatement("INSERT INTO permission(code,name,description,created_at,updated_at) VALUES(?,?,NULL,UTC_TIMESTAMP(6),UTC_TIMESTAMP(6))",Statement.RETURN_GENERATED_KEYS)) {
                insert.setString(1,code);insert.setString(2,code);require(insert.executeUpdate()==1,"Permission write failed");
                try(var key=insert.getGeneratedKeys()){require(key.next(),"Missing permission ID");permissions.put(code,key.getLong(1));}
            }
        }
        for(String pair:PAIRS)if(!existing.contains(pair)) {
            String[] parts=pair.split(":");
            try(var insert=c.prepareStatement("INSERT INTO role_permission(role_id,permission_id,created_at) VALUES(?,?,UTC_TIMESTAMP(6))")) {
                insert.setLong(1,roles.get(parts[0]));insert.setLong(2,permissions.get(parts[1]));require(insert.executeUpdate()==1,"Grant write failed");
            }
        }
        verify(c); // Exceptions propagate; caller/Flyway rolls back ALL registration and mapping DML.
    }
    public static void verify(Connection c) throws SQLException {
        var found=new HashSet<String>();var codes=new HashSet<String>();
        try(var sql=c.createStatement();var rows=sql.executeQuery("SELECT code,name,description FROM permission")) {
            while(rows.next())if(CODES.contains(rows.getString(1))){require(rows.getString(1).equals(rows.getString(2)) && rows.getString(3)==null,"Metadata mismatch");codes.add(rows.getString(1));}
        }
        require(codes.equals(CODES),"Expected exactly 11 canonical codes");
        try(var sql=c.createStatement();var rows=sql.executeQuery("SELECT r.code,p.code FROM role_permission rp JOIN app_role r ON r.id=rp.role_id JOIN permission p ON p.id=rp.permission_id")) {
            while(rows.next())if(CODES.contains(rows.getString(2)))require(found.add(rows.getString(1)+":"+rows.getString(2)),"Duplicate mapping");
        }
        require(found.equals(Set.copyOf(PAIRS)),"Expected exactly 17 approved pairs");
    }
    static void require(boolean valid,String reason) throws SQLException { if(!valid)throw new SQLException(reason); }
}
