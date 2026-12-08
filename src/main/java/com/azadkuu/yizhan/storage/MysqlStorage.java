package com.azadkuu.yizhan.storage;

import com.azadkuu.yizhan.config.PluginConfig;
import com.azadkuu.yizhan.model.ApiOrder;
import com.azadkuu.yizhan.model.DeliveryResult;
import com.azadkuu.yizhan.model.Gift;
import com.azadkuu.yizhan.model.LinkMail;
import com.azadkuu.yizhan.model.MailContact;
import com.azadkuu.yizhan.model.MailboxBlock;
import com.azadkuu.yizhan.model.Notification;
import com.azadkuu.yizhan.model.Route;
import com.azadkuu.yizhan.model.Shipment;
import com.azadkuu.yizhan.model.ShipmentStatus;
import com.azadkuu.yizhan.model.Station;
import com.azadkuu.yizhan.model.StationMode;
import com.azadkuu.yizhan.util.ItemSerializer;
import com.zaxxer.hikari.HikariConfig;
import com.zaxxer.hikari.HikariDataSource;
import org.bukkit.inventory.ItemStack;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.SQLIntegrityConstraintViolationException;
import java.sql.Statement;
import java.sql.Types;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.UUID;

public class MysqlStorage implements Storage {

    private final PluginConfig config;
    private HikariDataSource dataSource;
    private String prefix = "yz_";

    public MysqlStorage(PluginConfig config) {
        this.config = config;
    }

    @Override
    public void init() throws Exception {
        this.prefix = config.getTablePrefix();
        HikariConfig hc = new HikariConfig();
        hc.setJdbcUrl("jdbc:mysql://" + config.getDbHost() + ":" + config.getDbPort() + "/" + config.getDbName()
                + "?useSSL=" + config.isDbUseSsl()
                + "&allowPublicKeyRetrieval=true&characterEncoding=utf8&useUnicode=true&serverTimezone=UTC");
        hc.setUsername(config.getDbUser());
        hc.setPassword(config.getDbPassword());
        hc.setMaximumPoolSize(config.getDbPoolSize());
        hc.setPoolName("YizhanPool");
        hc.setConnectionTimeout(config.getDbConnectionTimeoutMs());
        hc.setInitializationFailTimeout(-1L);
        this.dataSource = new HikariDataSource(hc);
        createTables();
        try (Connection c = dataSource.getConnection()) {
            if (!c.isValid(5)) {
                throw new SQLException("database connection is not valid");
            }
        }
    }

    @Override
    public void close() {
        if (dataSource != null) {
            dataSource.close();
            dataSource = null;
        }
    }

    private Connection conn() throws SQLException {
        return dataSource.getConnection();
    }

    private void createTables() throws SQLException {
        String[] ddl = new String[]{
                "CREATE TABLE IF NOT EXISTS " + prefix + "stations ("
                        + "id VARCHAR(64) NOT NULL,"
                        + "server_id VARCHAR(64) NOT NULL,"
                        + "world VARCHAR(64) NOT NULL,"
                        + "x INT NOT NULL, y INT NOT NULL, z INT NOT NULL,"
                        + "mode VARCHAR(16) NOT NULL,"
                        + "title VARCHAR(64) NOT NULL,"
                        + "size INT NOT NULL,"
                        + "buffer_seconds INT NULL,"
                        + "version INT NOT NULL DEFAULT 0,"
                        + "created_at BIGINT NOT NULL,"
                        + "updated_at BIGINT NOT NULL,"
                        + "PRIMARY KEY (id),"
                        + "UNIQUE KEY uk_yz_location (server_id, world, x, y, z)"
                        + ") ENGINE=InnoDB DEFAULT CHARSET=utf8mb4",

                "CREATE TABLE IF NOT EXISTS " + prefix + "routes ("
                        + "id INT NOT NULL AUTO_INCREMENT,"
                        + "from_station VARCHAR(64) NOT NULL,"
                        + "to_station VARCHAR(64) NOT NULL,"
                        + "buffer_seconds INT NULL,"
                        + "enabled TINYINT NOT NULL DEFAULT 1,"
                        + "fee INT NOT NULL DEFAULT 0,"
                        + "PRIMARY KEY (id),"
                        + "UNIQUE KEY uk_yz_route (from_station, to_station)"
                        + ") ENGINE=InnoDB DEFAULT CHARSET=utf8mb4",

                "CREATE TABLE IF NOT EXISTS " + prefix + "shipments ("
                        + "id BIGINT NOT NULL AUTO_INCREMENT,"
                        + "route_id INT NULL,"
                        + "from_station VARCHAR(64) NOT NULL,"
                        + "to_station VARCHAR(64) NOT NULL,"
                        + "status VARCHAR(16) NOT NULL,"
                        + "depart_at BIGINT NOT NULL,"
                        + "arrive_at BIGINT NOT NULL,"
                        + "owner_uuid VARCHAR(36) NULL,"
                        + "version INT NOT NULL DEFAULT 0,"
                        + "PRIMARY KEY (id),"
                        + "KEY idx_yz_due (status, arrive_at)"
                        + ") ENGINE=InnoDB DEFAULT CHARSET=utf8mb4",

                "CREATE TABLE IF NOT EXISTS " + prefix + "shipment_items ("
                        + "shipment_id BIGINT NOT NULL,"
                        + "slot INT NOT NULL,"
                        + "item_data LONGBLOB NOT NULL,"
                        + "PRIMARY KEY (shipment_id, slot)"
                        + ") ENGINE=InnoDB DEFAULT CHARSET=utf8mb4",

                "CREATE TABLE IF NOT EXISTS " + prefix + "station_items ("
                        + "station_id VARCHAR(64) NOT NULL,"
                        + "slot INT NOT NULL,"
                        + "item_data LONGBLOB NOT NULL,"
                        + "PRIMARY KEY (station_id, slot)"
                        + ") ENGINE=InnoDB DEFAULT CHARSET=utf8mb4",

                "CREATE TABLE IF NOT EXISTS " + prefix + "notifications ("
                        + "id BIGINT NOT NULL AUTO_INCREMENT,"
                        + "player_uuid VARCHAR(36) NOT NULL,"
                        + "message TEXT NOT NULL,"
                        + "created_at BIGINT NOT NULL,"
                        + "delivered TINYINT NOT NULL DEFAULT 0,"
                        + "PRIMARY KEY (id),"
                        + "KEY idx_yz_notify (player_uuid, delivered)"
                        + ") ENGINE=InnoDB DEFAULT CHARSET=utf8mb4",

                "CREATE TABLE IF NOT EXISTS " + prefix + "mailbox_items ("
                        + "player_uuid VARCHAR(36) NOT NULL,"
                        + "slot INT NOT NULL,"
                        + "item_data LONGBLOB NOT NULL,"
                        + "PRIMARY KEY (player_uuid, slot)"
                        + ") ENGINE=InnoDB DEFAULT CHARSET=utf8mb4",

                "CREATE TABLE IF NOT EXISTS " + prefix + "daily_claims ("
                        + "player_uuid VARCHAR(36) NOT NULL,"
                        + "claim_date VARCHAR(10) NOT NULL,"
                        + "claimed_at BIGINT NOT NULL,"
                        + "PRIMARY KEY (player_uuid)"
                        + ") ENGINE=InnoDB DEFAULT CHARSET=utf8mb4",

                "CREATE TABLE IF NOT EXISTS " + prefix + "mailbox_blocks ("
                        + "server_id VARCHAR(64) NOT NULL,"
                        + "world VARCHAR(64) NOT NULL,"
                        + "x INT NOT NULL, y INT NOT NULL, z INT NOT NULL,"
                        + "created_at BIGINT NOT NULL,"
                        + "PRIMARY KEY (server_id)"
                        + ") ENGINE=InnoDB DEFAULT CHARSET=utf8mb4",

                "CREATE TABLE IF NOT EXISTS " + prefix + "daily_rewards ("
                        + "slot INT NOT NULL,"
                        + "item_data LONGBLOB NOT NULL,"
                        + "PRIMARY KEY (slot)"
                        + ") ENGINE=InnoDB DEFAULT CHARSET=utf8mb4",

                "CREATE TABLE IF NOT EXISTS " + prefix + "mailbox_overflow ("
                        + "id BIGINT NOT NULL AUTO_INCREMENT,"
                        + "player_uuid VARCHAR(36) NOT NULL,"
                        + "item_data LONGBLOB NOT NULL,"
                        + "created_at BIGINT NOT NULL,"
                        + "PRIMARY KEY (id),"
                        + "KEY idx_yz_overflow (player_uuid, id)"
                        + ") ENGINE=InnoDB DEFAULT CHARSET=utf8mb4",

                "CREATE TABLE IF NOT EXISTS " + prefix + "api_orders ("
                        + "order_id VARCHAR(64) NOT NULL PRIMARY KEY,"
                        + "player_uuid CHAR(36) NOT NULL,"
                        + "player_name VARCHAR(64) NOT NULL,"
                        + "gift_id VARCHAR(64) NOT NULL,"
                        + "amount INT NOT NULL,"
                        + "slots_used INT NOT NULL,"
                        + "status VARCHAR(16) NOT NULL,"
                        + "created_at BIGINT NOT NULL,"
                        + "KEY idx_api_orders_player (player_uuid)"
                        + ") ENGINE=InnoDB DEFAULT CHARSET=utf8mb4",

                "CREATE TABLE IF NOT EXISTS " + prefix + "discarded_items ("
                        + "id BIGINT NOT NULL AUTO_INCREMENT,"
                        + "shipment_id BIGINT NOT NULL,"
                        + "owner_uuid VARCHAR(36) NULL,"
                        + "from_station VARCHAR(64) NOT NULL,"
                        + "to_station VARCHAR(64) NOT NULL,"
                        + "item_data LONGBLOB NOT NULL,"
                        + "discarded_at BIGINT NOT NULL,"
                        + "PRIMARY KEY (id),"
                        + "KEY idx_yz_discard (owner_uuid, id)"
                        + ") ENGINE=InnoDB DEFAULT CHARSET=utf8mb4",

                "CREATE TABLE IF NOT EXISTS " + prefix + "player_mailbox_blocks ("
                        + "player_uuid VARCHAR(36) NOT NULL,"
                        + "server_id VARCHAR(64) NOT NULL,"
                        + "world VARCHAR(64) NOT NULL,"
                        + "x INT NOT NULL, y INT NOT NULL, z INT NOT NULL,"
                        + "created_at BIGINT NOT NULL,"
                        + "PRIMARY KEY (player_uuid, server_id)"
                        + ") ENGINE=InnoDB DEFAULT CHARSET=utf8mb4",

                "CREATE TABLE IF NOT EXISTS " + prefix + "mail_contacts ("
                        + "owner_uuid VARCHAR(36) NOT NULL,"
                        + "contact_uuid VARCHAR(36) NOT NULL,"
                        + "contact_name VARCHAR(64) NOT NULL,"
                        + "server_id VARCHAR(64) NOT NULL,"
                        + "added_at BIGINT NOT NULL,"
                        + "PRIMARY KEY (owner_uuid, contact_uuid, server_id)"
                        + ") ENGINE=InnoDB DEFAULT CHARSET=utf8mb4",

                "CREATE TABLE IF NOT EXISTS " + prefix + "link_mails ("
                        + "id BIGINT NOT NULL AUTO_INCREMENT,"
                        + "recipient_uuid VARCHAR(36) NOT NULL,"
                        + "sender_uuid VARCHAR(36) NOT NULL,"
                        + "sender_name VARCHAR(64) NOT NULL,"
                        + "server_id VARCHAR(64) NOT NULL,"
                        + "url VARCHAR(1024) NOT NULL,"
                        + "created_at BIGINT NOT NULL,"
                        + "read_at BIGINT NULL,"
                        + "PRIMARY KEY (id),"
                        + "KEY idx_link_mails (recipient_uuid, server_id)"
                        + ") ENGINE=InnoDB DEFAULT CHARSET=utf8mb4",

                "CREATE TABLE IF NOT EXISTS " + prefix + "video_cards ("
                        + "id BIGINT NOT NULL AUTO_INCREMENT,"
                        + "owner_uuid VARCHAR(36) NOT NULL,"
                        + "server_id VARCHAR(64) NOT NULL,"
                        + "url VARCHAR(1024) NOT NULL,"
                        + "title VARCHAR(128) NOT NULL,"
                        + "created_at BIGINT NOT NULL,"
                        + "used_at BIGINT NULL,"
                        + "used_by VARCHAR(36) NULL,"
                        + "PRIMARY KEY (id),"
                        + "KEY idx_video_cards (owner_uuid, created_at)"
                        + ") ENGINE=InnoDB DEFAULT CHARSET=utf8mb4",

                "CREATE TABLE IF NOT EXISTS " + prefix + "item_templates ("
                        + "code VARCHAR(64) NOT NULL,"
                        + "item_data LONGBLOB NOT NULL,"
                        + "created_at BIGINT NOT NULL,"
                        + "PRIMARY KEY (code)"
                        + ") ENGINE=InnoDB DEFAULT CHARSET=utf8mb4",

                // 礼物目录：物品以 ItemStack#serializeAsBytes() 的原始字节存快照，
                // 保证 API 发出去的物品与管理員设置时逐字节一致（含全部组件 / PDC）。
                "CREATE TABLE IF NOT EXISTS " + prefix + "gifts ("
                        + "gift_id VARCHAR(64) NOT NULL,"
                        + "display VARCHAR(128) NOT NULL,"
                        + "server_id VARCHAR(64) NOT NULL,"
                        + "created_at BIGINT NOT NULL,"
                        + "updated_at BIGINT NOT NULL,"
                        + "PRIMARY KEY (gift_id)"
                        + ") ENGINE=InnoDB DEFAULT CHARSET=utf8mb4",

                "CREATE TABLE IF NOT EXISTS " + prefix + "gift_items ("
                        + "gift_id VARCHAR(64) NOT NULL,"
                        + "seq INT NOT NULL,"
                        + "item_data LONGBLOB NOT NULL,"
                        + "PRIMARY KEY (gift_id, seq)"
                        + ") ENGINE=InnoDB DEFAULT CHARSET=utf8mb4"
        };
        try (Connection c = conn(); Statement st = c.createStatement()) {
            for (String sql : ddl) {
                st.executeUpdate(sql);
            }
            ensureColumn(c, prefix + "routes", "fee", "fee INT NOT NULL DEFAULT 0");
            ensureColumn(c, prefix + "shipments", "full_since", "full_since BIGINT NULL");
            // 早期版本 player_name 是 VARCHAR(32)，UUID 字符串（36 位）会被截断，放宽到 64
            ensureColumnLength(c, prefix + "api_orders", "player_name",
                    "player_name VARCHAR(64) NOT NULL", 64);
        }
    }

    /** 列宽幂等迁移：只有当前列宽小于目标值、或类型不是字符串时才 ALTER，重复启动不会报错。 */
    private void ensureColumnLength(Connection c, String table, String column, String ddl, int minLength)
            throws SQLException {
        String check = "SELECT CHARACTER_MAXIMUM_LENGTH FROM information_schema.COLUMNS "
                + "WHERE TABLE_SCHEMA=DATABASE() AND TABLE_NAME=? AND COLUMN_NAME=?";
        try (PreparedStatement ps = c.prepareStatement(check)) {
            ps.setString(1, table);
            ps.setString(2, column);
            try (ResultSet rs = ps.executeQuery()) {
                if (!rs.next()) {
                    // 表或列不存在（全新安装时理论上不会），交给建表语句负责
                    return;
                }
                long current = rs.getLong(1);
                if (!rs.wasNull() && current >= minLength) {
                    return;
                }
            }
        }
        try (Statement st = c.createStatement()) {
            st.executeUpdate("ALTER TABLE " + table + " MODIFY " + ddl);
        }
    }

    private void ensureColumn(Connection c, String table, String column, String ddl) throws SQLException {
        String check = "SELECT COUNT(*) FROM information_schema.COLUMNS "
                + "WHERE TABLE_SCHEMA=DATABASE() AND TABLE_NAME=? AND COLUMN_NAME=?";
        try (PreparedStatement ps = c.prepareStatement(check)) {
            ps.setString(1, table);
            ps.setString(2, column);
            try (ResultSet rs = ps.executeQuery()) {
                if (rs.next() && rs.getInt(1) > 0) {
                    return;
                }
            }
        }
        try (Statement st = c.createStatement()) {
            st.executeUpdate("ALTER TABLE " + table + " ADD COLUMN " + ddl);
        }
    }

    private Station mapStation(ResultSet rs) throws SQLException {
        Station station = new Station(rs.getString("id"));
        station.setServerId(rs.getString("server_id"));
        station.setWorld(rs.getString("world"));
        station.setX(rs.getInt("x"));
        station.setY(rs.getInt("y"));
        station.setZ(rs.getInt("z"));
        StationMode mode = StationMode.parse(rs.getString("mode"));
        station.setMode(mode == null ? StationMode.SEND : mode);
        station.setTitle(rs.getString("title"));
        station.setSize(rs.getInt("size"));
        int buffer = rs.getInt("buffer_seconds");
        station.setBufferSeconds(rs.wasNull() ? null : buffer);
        station.setVersion(rs.getInt("version"));
        return station;
    }

    private Shipment mapShipment(ResultSet rs) throws SQLException {
        Shipment shipment = new Shipment();
        shipment.setId(rs.getLong("id"));
        shipment.setRouteId(rs.getInt("route_id"));
        shipment.setFromStation(rs.getString("from_station"));
        shipment.setToStation(rs.getString("to_station"));
        try {
            shipment.setStatus(ShipmentStatus.valueOf(rs.getString("status")));
        } catch (IllegalArgumentException ex) {
            shipment.setStatus(ShipmentStatus.IN_TRANSIT);
        }
        shipment.setDepartAt(Instant.ofEpochMilli(rs.getLong("depart_at")));
        shipment.setArriveAt(Instant.ofEpochMilli(rs.getLong("arrive_at")));
        String owner = rs.getString("owner_uuid");
        shipment.setOwner(owner == null ? null : UUID.fromString(owner));
        shipment.setVersion(rs.getInt("version"));
        long fullSince = rs.getLong("full_since");
        if (!rs.wasNull()) {
            shipment.setFullSince(Instant.ofEpochMilli(fullSince));
        }
        return shipment;
    }

    private Route mapRoute(ResultSet rs) throws SQLException {
        Route route = new Route();
        route.setId(rs.getInt("id"));
        route.setFromStation(rs.getString("from_station"));
        route.setToStation(rs.getString("to_station"));
        int buffer = rs.getInt("buffer_seconds");
        route.setBufferSeconds(rs.wasNull() ? null : buffer);
        route.setEnabled(rs.getBoolean("enabled"));
        route.setFee(rs.getInt("fee"));
        return route;
    }

    private Station getStation(Connection c, String id) throws SQLException {
        try (PreparedStatement ps = c.prepareStatement("SELECT * FROM " + prefix + "stations WHERE id=?")) {
            ps.setString(1, id);
            try (ResultSet rs = ps.executeQuery()) {
                if (rs.next()) {
                    return mapStation(rs);
                }
            }
        }
        return null;
    }

    @Override
    public Station getStation(String id) {
        try (Connection c = conn()) {
            return getStation(c, id);
        } catch (SQLException ex) {
            throw new StorageException("getStation failed", ex);
        }
    }

    @Override
    public Station getStationAt(String serverId, String world, int x, int y, int z) {
        String sql = "SELECT * FROM " + prefix + "stations WHERE server_id=? AND world=? AND x=? AND y=? AND z=?";
        try (Connection c = conn(); PreparedStatement ps = c.prepareStatement(sql)) {
            ps.setString(1, serverId);
            ps.setString(2, world);
            ps.setInt(3, x);
            ps.setInt(4, y);
            ps.setInt(5, z);
            try (ResultSet rs = ps.executeQuery()) {
                if (rs.next()) {
                    return mapStation(rs);
                }
            }
        } catch (SQLException ex) {
            throw new StorageException("getStationAt failed", ex);
        }
        return null;
    }

    @Override
    public List<Station> listStations() {
        List<Station> out = new ArrayList<>();
        try (Connection c = conn();
             PreparedStatement ps = c.prepareStatement("SELECT * FROM " + prefix + "stations ORDER BY id");
             ResultSet rs = ps.executeQuery()) {
            while (rs.next()) {
                out.add(mapStation(rs));
            }
        } catch (SQLException ex) {
            throw new StorageException("listStations failed", ex);
        }
        return out;
    }

    @Override
    public void saveStation(Station station) {
        String sql = "INSERT INTO " + prefix + "stations "
                + "(id, server_id, world, x, y, z, mode, title, size, buffer_seconds, version, created_at, updated_at) "
                + "VALUES (?,?,?,?,?,?,?,?,?,?,0,?,?) "
                + "ON DUPLICATE KEY UPDATE server_id=VALUES(server_id), world=VALUES(world), x=VALUES(x), y=VALUES(y), "
                + "z=VALUES(z), mode=VALUES(mode), title=VALUES(title), size=VALUES(size), "
                + "buffer_seconds=VALUES(buffer_seconds), updated_at=VALUES(updated_at)";
        long now = System.currentTimeMillis();
        try (Connection c = conn(); PreparedStatement ps = c.prepareStatement(sql)) {
            ps.setString(1, station.getId());
            ps.setString(2, station.getServerId());
            ps.setString(3, station.getWorld());
            ps.setInt(4, station.getX());
            ps.setInt(5, station.getY());
            ps.setInt(6, station.getZ());
            ps.setString(7, station.getMode().name());
            ps.setString(8, station.getTitle());
            ps.setInt(9, station.getSize());
            if (station.getBufferSeconds() == null) {
                ps.setNull(10, Types.INTEGER);
            } else {
                ps.setInt(10, station.getBufferSeconds());
            }
            ps.setLong(11, now);
            ps.setLong(12, now);
            ps.executeUpdate();
        } catch (SQLException ex) {
            throw new StorageException("saveStation failed", ex);
        }
    }

    @Override
    public void deleteStation(String id) {
        try (Connection c = conn()) {
            c.setAutoCommit(false);
            try (PreparedStatement ps = c.prepareStatement("DELETE FROM " + prefix + "stations WHERE id=?")) {
                ps.setString(1, id);
                ps.executeUpdate();
                try (PreparedStatement ps2 = c.prepareStatement("DELETE FROM " + prefix + "station_items WHERE station_id=?")) {
                    ps2.setString(1, id);
                    ps2.executeUpdate();
                }
                c.commit();
            } catch (SQLException ex) {
                c.rollback();
                throw ex;
            } finally {
                try {
                    c.setAutoCommit(true);
                } catch (SQLException ignored) {
                }
            }
        } catch (SQLException ex) {
            throw new StorageException("deleteStation failed", ex);
        }
    }

    @Override
    public Route getRoute(String from, String to) {
        String sql = "SELECT * FROM " + prefix + "routes WHERE from_station=? AND to_station=?";
        try (Connection c = conn(); PreparedStatement ps = c.prepareStatement(sql)) {
            ps.setString(1, from);
            ps.setString(2, to);
            try (ResultSet rs = ps.executeQuery()) {
                if (rs.next()) {
                    return mapRoute(rs);
                }
            }
        } catch (SQLException ex) {
            throw new StorageException("getRoute failed", ex);
        }
        return null;
    }

    @Override
    public Route getRouteById(int id) {
        try (Connection c = conn(); PreparedStatement ps = c.prepareStatement("SELECT * FROM " + prefix + "routes WHERE id=?")) {
            ps.setInt(1, id);
            try (ResultSet rs = ps.executeQuery()) {
                if (rs.next()) {
                    return mapRoute(rs);
                }
            }
        } catch (SQLException ex) {
            throw new StorageException("getRouteById failed", ex);
        }
        return null;
    }

    @Override
    public List<Route> listRoutesFrom(String fromStation) {
        List<Route> out = new ArrayList<>();
        String sql = "SELECT * FROM " + prefix + "routes WHERE from_station=? AND enabled=1 ORDER BY id";
        try (Connection c = conn(); PreparedStatement ps = c.prepareStatement(sql)) {
            ps.setString(1, fromStation);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    out.add(mapRoute(rs));
                }
            }
        } catch (SQLException ex) {
            throw new StorageException("listRoutesFrom failed", ex);
        }
        return out;
    }

    @Override
    public void saveRoute(Route route) {
        String sql = "INSERT INTO " + prefix + "routes (from_station, to_station, buffer_seconds, enabled, fee) VALUES (?,?,?,?,?) "
                + "ON DUPLICATE KEY UPDATE buffer_seconds=VALUES(buffer_seconds), enabled=VALUES(enabled), fee=VALUES(fee)";
        try (Connection c = conn(); PreparedStatement ps = c.prepareStatement(sql)) {
            ps.setString(1, route.getFromStation());
            ps.setString(2, route.getToStation());
            if (route.getBufferSeconds() == null) {
                ps.setNull(3, Types.INTEGER);
            } else {
                ps.setInt(3, route.getBufferSeconds());
            }
            ps.setBoolean(4, route.isEnabled());
            ps.setInt(5, route.getFee());
            ps.executeUpdate();
        } catch (SQLException ex) {
            throw new StorageException("saveRoute failed", ex);
        }
    }

    @Override
    public int countRoutesAt(String stationId) {
        String sql = "SELECT COUNT(*) FROM " + prefix + "routes WHERE from_station=? OR to_station=?";
        try (Connection c = conn(); PreparedStatement ps = c.prepareStatement(sql)) {
            ps.setString(1, stationId);
            ps.setString(2, stationId);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() ? rs.getInt(1) : 0;
            }
        } catch (SQLException ex) {
            throw new StorageException("countRoutesAt failed", ex);
        }
    }

    @Override
    public int deleteRoutesAt(String stationId) {
        String sql = "DELETE FROM " + prefix + "routes WHERE from_station=? OR to_station=?";
        try (Connection c = conn(); PreparedStatement ps = c.prepareStatement(sql)) {
            ps.setString(1, stationId);
            ps.setString(2, stationId);
            return ps.executeUpdate();
        } catch (SQLException ex) {
            throw new StorageException("deleteRoutesAt failed", ex);
        }
    }

    @Override
    public void deleteRoute(String from, String to) {
        try (Connection c = conn(); PreparedStatement ps = c.prepareStatement("DELETE FROM " + prefix + "routes WHERE from_station=? AND to_station=?")) {
            ps.setString(1, from);
            ps.setString(2, to);
            ps.executeUpdate();
        } catch (SQLException ex) {
            throw new StorageException("deleteRoute failed", ex);
        }
    }

    @Override
    public long createShipment(Route route, UUID owner, Instant departAt, Instant arriveAt, Map<Integer, ItemStack> items) {
        String insertShipment = "INSERT INTO " + prefix + "shipments "
                + "(route_id, from_station, to_station, status, depart_at, arrive_at, owner_uuid, version) "
                + "VALUES (?,?,?,?,?,?,?,0)";
        try (Connection c = conn()) {
            c.setAutoCommit(false);
            try {
                long shipmentId;
                try (PreparedStatement ps = c.prepareStatement(insertShipment, Statement.RETURN_GENERATED_KEYS)) {
                    if (route.getId() > 0) {
                        ps.setInt(1, route.getId());
                    } else {
                        ps.setNull(1, Types.INTEGER);
                    }
                    ps.setString(2, route.getFromStation());
                    ps.setString(3, route.getToStation());
                    ps.setString(4, ShipmentStatus.IN_TRANSIT.name());
                    ps.setLong(5, departAt.toEpochMilli());
                    ps.setLong(6, arriveAt.toEpochMilli());
                    if (owner == null) {
                        ps.setNull(7, Types.VARCHAR);
                    } else {
                        ps.setString(7, owner.toString());
                    }
                    ps.executeUpdate();
                    try (ResultSet keys = ps.getGeneratedKeys()) {
                        if (!keys.next()) {
                            throw new SQLException("no generated shipment id");
                        }
                        shipmentId = keys.getLong(1);
                    }
                }
                try (PreparedStatement ps = c.prepareStatement("INSERT INTO " + prefix + "shipment_items (shipment_id, slot, item_data) VALUES (?,?,?)")) {
                    for (Map.Entry<Integer, ItemStack> entry : items.entrySet()) {
                        ItemStack item = entry.getValue();
                        if (item == null || item.getType().isAir()) {
                            continue;
                        }
                        ps.setLong(1, shipmentId);
                        ps.setInt(2, entry.getKey());
                        ps.setBytes(3, ItemSerializer.serialize(item));
                        ps.addBatch();
                    }
                    ps.executeBatch();
                }
                c.commit();
                return shipmentId;
            } catch (SQLException ex) {
                c.rollback();
                throw ex;
            } finally {
                try {
                    c.setAutoCommit(true);
                } catch (SQLException ignored) {
                }
            }
        } catch (SQLException ex) {
            throw new StorageException("createShipment failed", ex);
        }
    }

    @Override
    public List<Shipment> listDueShipments(int limit) {
        List<Shipment> out = new ArrayList<>();
        String sql = "SELECT * FROM " + prefix + "shipments WHERE status='IN_TRANSIT' AND arrive_at<=? ORDER BY arrive_at ASC LIMIT ?";
        try (Connection c = conn(); PreparedStatement ps = c.prepareStatement(sql)) {
            ps.setLong(1, System.currentTimeMillis());
            ps.setInt(2, limit);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    out.add(mapShipment(rs));
                }
            }
        } catch (SQLException ex) {
            throw new StorageException("listDueShipments failed", ex);
        }
        return out;
    }

    @Override
    public List<Shipment> listInTransitTo(String toStation) {
        return listInTransit("to_station", toStation);
    }

    @Override
    public List<Shipment> listInTransitFrom(String fromStation) {
        return listInTransit("from_station", fromStation);
    }

    private List<Shipment> listInTransit(String column, String value) {
        List<Shipment> out = new ArrayList<>();
        String sql = "SELECT * FROM " + prefix + "shipments WHERE status='IN_TRANSIT' AND " + column + "=? ORDER BY arrive_at ASC";
        try (Connection c = conn(); PreparedStatement ps = c.prepareStatement(sql)) {
            ps.setString(1, value);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    out.add(mapShipment(rs));
                }
            }
        } catch (SQLException ex) {
            throw new StorageException("listInTransit failed", ex);
        }
        return out;
    }

    @Override
    public void loadShipmentItems(Shipment shipment) {
        Map<Integer, ItemStack> items = new TreeMap<>();
        try (Connection c = conn();
             PreparedStatement ps = c.prepareStatement("SELECT slot, item_data FROM " + prefix + "shipment_items WHERE shipment_id=? ORDER BY slot")) {
            ps.setLong(1, shipment.getId());
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    ItemStack item = ItemSerializer.deserialize(rs.getBytes(2));
                    if (item != null && !item.getType().isAir()) {
                        items.put(rs.getInt(1), item);
                    }
                }
            }
        } catch (SQLException ex) {
            throw new StorageException("loadShipmentItems failed", ex);
        }
        shipment.setItems(items);
    }

    private Map<Integer, byte[]> loadShipmentItemBytes(Connection c, long shipmentId) throws SQLException {
        Map<Integer, byte[]> items = new LinkedHashMap<>();
        try (PreparedStatement ps = c.prepareStatement("SELECT slot, item_data FROM " + prefix + "shipment_items WHERE shipment_id=? ORDER BY slot")) {
            ps.setLong(1, shipmentId);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    items.put(rs.getInt(1), rs.getBytes(2));
                }
            }
        }
        return items;
    }

    private Set<Integer> loadOccupiedSlots(Connection c, String stationId) throws SQLException {
        Set<Integer> occupied = new HashSet<>();
        try (PreparedStatement ps = c.prepareStatement("SELECT slot FROM " + prefix + "station_items WHERE station_id=?")) {
            ps.setString(1, stationId);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    occupied.add(rs.getInt(1));
                }
            }
        }
        return occupied;
    }

    private List<Integer> freeSlots(int size, Set<Integer> occupied) {
        List<Integer> free = new ArrayList<>();
        for (int i = 0; i < size; i++) {
            if (!occupied.contains(i)) {
                free.add(i);
            }
        }
        return free;
    }

    /**
     * 往空槽写物品。用 INSERT IGNORE：多台子服同时投递到同一个站点时，
     * 抢占同一槽位的一方写不进去（返回 0），由调用方回滚重试，而不是静默覆盖别人的货。
     */
    private int insertStationItems(Connection c, String stationId, List<Integer> slots, Map<Integer, byte[]> items) throws SQLException {
        try (PreparedStatement ps = c.prepareStatement("INSERT IGNORE INTO " + prefix
                + "station_items (station_id, slot, item_data) VALUES (?,?,?)")) {
            int index = 0;
            for (byte[] data : items.values()) {
                ps.setString(1, stationId);
                ps.setInt(2, slots.get(index++));
                ps.setBytes(3, data);
                ps.addBatch();
            }
            int inserted = 0;
            for (int count : ps.executeBatch()) {
                if (count > 0 || count == Statement.SUCCESS_NO_INFO) {
                    inserted++;
                }
            }
            return inserted;
        }
    }

    private void touchStationVersion(Connection c, String stationId) throws SQLException {
        try (PreparedStatement ps = c.prepareStatement("UPDATE " + prefix + "stations SET version=version+1, updated_at=? WHERE id=?")) {
            ps.setLong(1, System.currentTimeMillis());
            ps.setString(2, stationId);
            ps.executeUpdate();
        }
    }

    @Override
    public DeliveryResult deliverShipment(long shipmentId) {
        try (Connection c = conn()) {
            c.setAutoCommit(false);
            try {
                String toStation;
                try (PreparedStatement ps = c.prepareStatement("SELECT to_station FROM " + prefix + "shipments WHERE id=? AND status='IN_TRANSIT'")) {
                    ps.setLong(1, shipmentId);
                    try (ResultSet rs = ps.executeQuery()) {
                        if (!rs.next()) {
                            c.rollback();
                            return DeliveryResult.SKIPPED;
                        }
                        toStation = rs.getString(1);
                    }
                }
                Station station = getStation(c, toStation);
                if (station == null) {
                    c.rollback();
                    return DeliveryResult.SKIPPED;
                }
                Map<Integer, byte[]> items = loadShipmentItemBytes(c, shipmentId);
                if (items.isEmpty()) {
                    c.rollback();
                    return DeliveryResult.SKIPPED;
                }
                List<Integer> free = freeSlots(station.getSize(), loadOccupiedSlots(c, toStation));
                if (free.size() < items.size()) {
                    c.rollback();
                    return DeliveryResult.WAITING_FULL;
                }
                if (insertStationItems(c, toStation, free, items) < items.size()) {
                    // 槽位被别的子服抢走，回滚后等下一轮投递
                    c.rollback();
                    return DeliveryResult.SKIPPED;
                }
                int affected;
                try (PreparedStatement ps = c.prepareStatement("UPDATE " + prefix
                        + "shipments SET status='DELIVERED', full_since=NULL, version=version+1 WHERE id=? AND status='IN_TRANSIT'")) {
                    ps.setLong(1, shipmentId);
                    affected = ps.executeUpdate();
                }
                if (affected == 0) {
                    c.rollback();
                    return DeliveryResult.SKIPPED;
                }
                touchStationVersion(c, toStation);
                c.commit();
                return DeliveryResult.DELIVERED;
            } catch (SQLException ex) {
                c.rollback();
                throw ex;
            } finally {
                try {
                    c.setAutoCommit(true);
                } catch (SQLException ignored) {
                }
            }
        } catch (SQLException ex) {
            throw new StorageException("deliverShipment failed", ex);
        }
    }

    @Override
    public boolean markShipmentFull(long shipmentId) {
        try (Connection c = conn();
             PreparedStatement ps = c.prepareStatement("UPDATE " + prefix
                     + "shipments SET full_since=? WHERE id=? AND status='IN_TRANSIT' AND full_since IS NULL")) {
            ps.setLong(1, System.currentTimeMillis());
            ps.setLong(2, shipmentId);
            return ps.executeUpdate() > 0;
        } catch (SQLException ex) {
            throw new StorageException("markShipmentFull failed", ex);
        }
    }

    @Override
    public List<Shipment> listShipmentsStuckFull(int limit, long fullBeforeMillis) {
        List<Shipment> out = new ArrayList<>();
        String sql = "SELECT * FROM " + prefix + "shipments WHERE status='IN_TRANSIT' "
                + "AND full_since IS NOT NULL AND full_since<=? ORDER BY full_since ASC LIMIT ?";
        try (Connection c = conn(); PreparedStatement ps = c.prepareStatement(sql)) {
            ps.setLong(1, fullBeforeMillis);
            ps.setInt(2, limit);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    out.add(mapShipment(rs));
                }
            }
        } catch (SQLException ex) {
            throw new StorageException("listShipmentsStuckFull failed", ex);
        }
        return out;
    }

    @Override
    public boolean discardShipment(long shipmentId) {
        try (Connection c = conn()) {
            c.setAutoCommit(false);
            try {
                long sid;
                UUID owner;
                String fromStation;
                String toStation;
                try (PreparedStatement ps = c.prepareStatement("SELECT id, owner_uuid, from_station, to_station FROM " + prefix
                        + "shipments WHERE id=? AND status='IN_TRANSIT' FOR UPDATE")) {
                    ps.setLong(1, shipmentId);
                    try (ResultSet rs = ps.executeQuery()) {
                        if (!rs.next()) {
                            c.rollback();
                            return false;
                        }
                        sid = rs.getLong(1);
                        String raw = rs.getString(2);
                        owner = raw == null ? null : UUID.fromString(raw);
                        fromStation = rs.getString(3);
                        toStation = rs.getString(4);
                    }
                }
                Map<Integer, byte[]> items = loadShipmentItemBytes(c, shipmentId);
                if (!items.isEmpty()) {
                    long now = System.currentTimeMillis();
                    try (PreparedStatement ps = c.prepareStatement("INSERT INTO " + prefix
                            + "discarded_items (shipment_id, owner_uuid, from_station, to_station, item_data, discarded_at) VALUES (?,?,?,?,?,?)")) {
                        for (byte[] data : items.values()) {
                            ps.setLong(1, sid);
                            ps.setString(2, owner == null ? null : owner.toString());
                            ps.setString(3, fromStation);
                            ps.setString(4, toStation);
                            ps.setBytes(5, data);
                            ps.setLong(6, now);
                            ps.addBatch();
                        }
                        ps.executeBatch();
                    }
                }
                try (PreparedStatement ps = c.prepareStatement("UPDATE " + prefix
                        + "shipments SET status='DISCARDED', full_since=NULL, version=version+1 WHERE id=? AND status='IN_TRANSIT'")) {
                    ps.setLong(1, shipmentId);
                    ps.executeUpdate();
                }
                deleteShipmentItems(c, shipmentId);
                c.commit();
                return true;
            } catch (SQLException ex) {
                c.rollback();
                throw ex;
            } finally {
                try {
                    c.setAutoCommit(true);
                } catch (SQLException ignored) {
                }
            }
        } catch (SQLException ex) {
            throw new StorageException("discardShipment failed", ex);
        }
    }

    @Override
    public Map<Long, ItemStack> listDiscardedItems() {
        Map<Long, ItemStack> out = new LinkedHashMap<>();
        String sql = "SELECT id, item_data FROM " + prefix + "discarded_items ORDER BY id ASC";
        try (Connection c = conn(); PreparedStatement ps = c.prepareStatement(sql)) {
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    long id = rs.getLong(1);
                    byte[] data = rs.getBytes(2);
                    ItemStack item = ItemSerializer.deserialize(data);
                    if (item != null && !item.getType().isAir()) {
                        out.put(id, item);
                    }
                }
            }
        } catch (SQLException ex) {
            throw new StorageException("listDiscardedItems failed", ex);
        }
        return out;
    }

    @Override
    public boolean claimDiscardedItem(long id) {
        try (Connection c = conn(); PreparedStatement ps = c.prepareStatement("DELETE FROM " + prefix + "discarded_items WHERE id=?")) {
            ps.setLong(1, id);
            return ps.executeUpdate() > 0;
        } catch (SQLException ex) {
            throw new StorageException("claimDiscardedItem failed", ex);
        }
    }

    @Override
    public int countDiscardedItems() {
        try (Connection c = conn(); PreparedStatement ps = c.prepareStatement("SELECT COUNT(*) FROM " + prefix + "discarded_items")) {
            try (ResultSet rs = ps.executeQuery()) {
                if (rs.next()) {
                    return rs.getInt(1);
                }
            }
        } catch (SQLException ex) {
            throw new StorageException("countDiscardedItems failed", ex);
        }
        return 0;
    }

    private void deleteShipmentItems(Connection c, long shipmentId) throws SQLException {
        try (PreparedStatement ps = c.prepareStatement("DELETE FROM " + prefix + "shipment_items WHERE shipment_id=?")) {
            ps.setLong(1, shipmentId);
            ps.executeUpdate();
        }
    }

    @Override
    public int countStationStacks(String stationId) {
        return countStacks("SELECT COUNT(*) FROM " + prefix + "station_items WHERE station_id=?", stationId);
    }

    @Override
    public int countInTransitStacks(String toStation) {
        String sql = "SELECT COUNT(*) FROM " + prefix + "shipment_items i JOIN " + prefix
                + "shipments s ON s.id=i.shipment_id WHERE s.status='IN_TRANSIT' AND s.to_station=?";
        return countStacks(sql, toStation);
    }

    private int countStacks(String sql, String value) {
        try (Connection c = conn(); PreparedStatement ps = c.prepareStatement(sql)) {
            ps.setString(1, value);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() ? rs.getInt(1) : 0;
            }
        } catch (SQLException ex) {
            throw new StorageException("countStacks failed", ex);
        }
    }

    @Override
    public boolean cancelShipment(long shipmentId) {
        try (Connection c = conn()) {
            c.setAutoCommit(false);
            try {
                String fromStation;
                try (PreparedStatement ps = c.prepareStatement("SELECT from_station FROM " + prefix + "shipments WHERE id=? AND status='IN_TRANSIT'")) {
                    ps.setLong(1, shipmentId);
                    try (ResultSet rs = ps.executeQuery()) {
                        if (!rs.next()) {
                            c.rollback();
                            return false;
                        }
                        fromStation = rs.getString(1);
                    }
                }
                Station station = getStation(c, fromStation);
                if (station == null) {
                    c.rollback();
                    return false;
                }
                Map<Integer, byte[]> items = loadShipmentItemBytes(c, shipmentId);
                if (items.isEmpty()) {
                    c.rollback();
                    return false;
                }
                List<Integer> free = freeSlots(station.getSize(), loadOccupiedSlots(c, fromStation));
                if (free.size() < items.size()) {
                    c.rollback();
                    return false;
                }
                insertStationItems(c, fromStation, free, items);
                int affected;
                try (PreparedStatement ps = c.prepareStatement("UPDATE " + prefix + "shipments SET status='CANCELLED', version=version+1 WHERE id=? AND status='IN_TRANSIT'")) {
                    ps.setLong(1, shipmentId);
                    affected = ps.executeUpdate();
                }
                if (affected == 0) {
                    c.rollback();
                    return false;
                }
                touchStationVersion(c, fromStation);
                c.commit();
                return true;
            } catch (SQLException ex) {
                c.rollback();
                throw ex;
            } finally {
                try {
                    c.setAutoCommit(true);
                } catch (SQLException ignored) {
                }
            }
        } catch (SQLException ex) {
            throw new StorageException("cancelShipment failed", ex);
        }
    }

    @Override
    public Map<Integer, ItemStack> loadStationItems(String stationId) {
        Map<Integer, ItemStack> out = new TreeMap<>();
        try (Connection c = conn();
             PreparedStatement ps = c.prepareStatement("SELECT slot, item_data FROM " + prefix + "station_items WHERE station_id=? ORDER BY slot")) {
            ps.setString(1, stationId);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    ItemStack item = ItemSerializer.deserialize(rs.getBytes(2));
                    if (item != null && !item.getType().isAir()) {
                        out.put(rs.getInt(1), item);
                    }
                }
            }
        } catch (SQLException ex) {
            throw new StorageException("loadStationItems failed", ex);
        }
        return out;
    }

    @Override
    public int saveStationItems(String stationId, Map<Integer, ItemStack> items, int expectedVersion) {
        try (Connection c = conn()) {
            c.setAutoCommit(false);
            try {
                int newVersion = expectedVersion + 1;
                if (expectedVersion < 0) {
                    try (PreparedStatement ps = c.prepareStatement("UPDATE " + prefix + "stations SET version=version+1, updated_at=? WHERE id=?")) {
                        ps.setLong(1, System.currentTimeMillis());
                        ps.setString(2, stationId);
                        ps.executeUpdate();
                    }
                } else {
                    int affected;
                    try (PreparedStatement ps = c.prepareStatement("UPDATE " + prefix + "stations SET version=version+1, updated_at=? WHERE id=? AND version=?")) {
                        ps.setLong(1, System.currentTimeMillis());
                        ps.setString(2, stationId);
                        ps.setInt(3, expectedVersion);
                        affected = ps.executeUpdate();
                    }
                    if (affected == 0) {
                        c.rollback();
                        return -1;
                    }
                }
                try (PreparedStatement ps = c.prepareStatement("DELETE FROM " + prefix + "station_items WHERE station_id=?")) {
                    ps.setString(1, stationId);
                    ps.executeUpdate();
                }
                try (PreparedStatement ps = c.prepareStatement("INSERT INTO " + prefix + "station_items (station_id, slot, item_data) VALUES (?,?,?)")) {
                    for (Map.Entry<Integer, ItemStack> entry : items.entrySet()) {
                        ItemStack item = entry.getValue();
                        if (item == null || item.getType().isAir()) {
                            continue;
                        }
                        ps.setString(1, stationId);
                        ps.setInt(2, entry.getKey());
                        ps.setBytes(3, ItemSerializer.serialize(item));
                        ps.addBatch();
                    }
                    ps.executeBatch();
                }
                c.commit();
                return newVersion;
            } catch (SQLException ex) {
                c.rollback();
                throw ex;
            } finally {
                try {
                    c.setAutoCommit(true);
                } catch (SQLException ignored) {
                }
            }
        } catch (SQLException ex) {
            throw new StorageException("saveStationItems failed", ex);
        }
    }

    @Override
    public void pushNotification(UUID player, String message) {
        String sql = "INSERT INTO " + prefix + "notifications (player_uuid, message, created_at, delivered) VALUES (?,?,?,0)";
        try (Connection c = conn(); PreparedStatement ps = c.prepareStatement(sql)) {
            ps.setString(1, player.toString());
            ps.setString(2, message);
            ps.setLong(3, System.currentTimeMillis());
            ps.executeUpdate();
        } catch (SQLException ex) {
            throw new StorageException("pushNotification failed", ex);
        }
    }

    @Override
    public List<Notification> claimNotifications(UUID player) {
        List<Notification> out = new ArrayList<>();
        try (Connection c = conn()) {
            c.setAutoCommit(false);
            try {
                List<Long> ids = new ArrayList<>();
                try (PreparedStatement ps = c.prepareStatement("SELECT id, message, created_at FROM " + prefix
                        + "notifications WHERE player_uuid=? AND delivered=0 ORDER BY id LIMIT 200 FOR UPDATE")) {
                    ps.setString(1, player.toString());
                    try (ResultSet rs = ps.executeQuery()) {
                        while (rs.next()) {
                            out.add(new Notification(rs.getLong(1), player, rs.getString(2), rs.getLong(3)));
                            ids.add(rs.getLong(1));
                        }
                    }
                }
                if (!ids.isEmpty()) {
                    StringBuilder sql = new StringBuilder("UPDATE " + prefix + "notifications SET delivered=1 WHERE id IN (");
                    for (int i = 0; i < ids.size(); i++) {
                        if (i > 0) {
                            sql.append(',');
                        }
                        sql.append('?');
                    }
                    sql.append(')');
                    try (PreparedStatement ps = c.prepareStatement(sql.toString())) {
                        for (int i = 0; i < ids.size(); i++) {
                            ps.setLong(i + 1, ids.get(i));
                        }
                        ps.executeUpdate();
                    }
                }
                c.commit();
                return out;
            } catch (SQLException ex) {
                c.rollback();
                throw ex;
            } finally {
                try {
                    c.setAutoCommit(true);
                } catch (SQLException ignored) {
                }
            }
        } catch (SQLException ex) {
            throw new StorageException("claimNotifications failed", ex);
        }
    }

    @Override
    public Map<UUID, List<Notification>> claimNotificationsBatch(List<UUID> players) {
        if (players == null || players.isEmpty()) {
            return Map.of();
        }
        Map<UUID, List<Notification>> result = new LinkedHashMap<>();
        try (Connection c = conn()) {
            c.setAutoCommit(false);
            try {
                List<Long> ids = new ArrayList<>();
                StringBuilder selectSql = new StringBuilder("SELECT id, player_uuid, message, created_at FROM ")
                        .append(prefix).append("notifications WHERE player_uuid IN (");
                for (int i = 0; i < players.size(); i++) {
                    if (i > 0) {
                        selectSql.append(',');
                    }
                    selectSql.append('?');
                }
                selectSql.append(") AND delivered=0 ORDER BY id LIMIT 1000 FOR UPDATE");
                try (PreparedStatement ps = c.prepareStatement(selectSql.toString())) {
                    for (int i = 0; i < players.size(); i++) {
                        ps.setString(i + 1, players.get(i).toString());
                    }
                    try (ResultSet rs = ps.executeQuery()) {
                        while (rs.next()) {
                            long id = rs.getLong(1);
                            UUID player = UUID.fromString(rs.getString(2));
                            String message = rs.getString(3);
                            long createdAt = rs.getLong(4);
                            result.computeIfAbsent(player, k -> new ArrayList<>())
                                    .add(new Notification(id, player, message, createdAt));
                            ids.add(id);
                        }
                    }
                }
                if (!ids.isEmpty()) {
                    StringBuilder updateSql = new StringBuilder("UPDATE ")
                            .append(prefix).append("notifications SET delivered=1 WHERE id IN (");
                    for (int i = 0; i < ids.size(); i++) {
                        if (i > 0) {
                            updateSql.append(',');
                        }
                        updateSql.append('?');
                    }
                    updateSql.append(')');
                    try (PreparedStatement ps = c.prepareStatement(updateSql.toString())) {
                        for (int i = 0; i < ids.size(); i++) {
                            ps.setLong(i + 1, ids.get(i));
                        }
                        ps.executeUpdate();
                    }
                }
                c.commit();
                return result;
            } catch (SQLException ex) {
                c.rollback();
                throw ex;
            } finally {
                try {
                    c.setAutoCommit(true);
                } catch (SQLException ignored) {
                }
            }
        } catch (SQLException ex) {
            throw new StorageException("claimNotificationsBatch failed", ex);
        }
    }

    @Override
    public Map<Integer, ItemStack> loadMailboxItems(UUID player) {
        Map<Integer, ItemStack> out = new TreeMap<>();
        String sql = "SELECT slot, item_data FROM " + prefix + "mailbox_items WHERE player_uuid=? ORDER BY slot";
        try (Connection c = conn(); PreparedStatement ps = c.prepareStatement(sql)) {
            ps.setString(1, player.toString());
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    ItemStack item = ItemSerializer.deserialize(rs.getBytes(2));
                    if (item != null && !item.getType().isAir()) {
                        out.put(rs.getInt(1), item);
                    }
                }
            }
        } catch (SQLException ex) {
            throw new StorageException("loadMailboxItems failed", ex);
        }
        return out;
    }

    @Override
    public void saveMailboxItems(UUID player, Map<Integer, ItemStack> items, Collection<Integer> clearSlots) {
        try (Connection c = conn()) {
            c.setAutoCommit(false);
            try {
                if (clearSlots != null && !clearSlots.isEmpty()) {
                    StringBuilder sql = new StringBuilder("DELETE FROM " + prefix
                            + "mailbox_items WHERE player_uuid=? AND slot IN (");
                    int index = 0;
                    for (Integer ignored : clearSlots) {
                        sql.append(index++ == 0 ? "?" : ",?");
                    }
                    sql.append(")");
                    try (PreparedStatement ps = c.prepareStatement(sql.toString())) {
                        ps.setString(1, player.toString());
                        int i = 2;
                        for (Integer slot : clearSlots) {
                            ps.setInt(i++, slot);
                        }
                        ps.executeUpdate();
                    }
                }
                try (PreparedStatement ps = c.prepareStatement("INSERT INTO " + prefix
                        + "mailbox_items (player_uuid, slot, item_data) VALUES (?,?,?) "
                        + "ON DUPLICATE KEY UPDATE item_data=VALUES(item_data)")) {
                    for (Map.Entry<Integer, ItemStack> entry : items.entrySet()) {
                        ItemStack item = entry.getValue();
                        if (item == null || item.getType().isAir()) {
                            continue;
                        }
                        ps.setString(1, player.toString());
                        ps.setInt(2, entry.getKey());
                        ps.setBytes(3, ItemSerializer.serialize(item));
                        ps.addBatch();
                    }
                    ps.executeBatch();
                }
                c.commit();
            } catch (SQLException ex) {
                c.rollback();
                throw ex;
            } finally {
                try {
                    c.setAutoCommit(true);
                } catch (SQLException ignored) {
                }
            }
        } catch (SQLException ex) {
            throw new StorageException("saveMailboxItems failed", ex);
        }
    }

    @Override
    public int depositToMailbox(UUID player, List<ItemStack> items, int size) {
        try (Connection c = conn()) {
            c.setAutoCommit(false);
            try {
                int stashed = depositToMailboxInternal(c, player, items, size);
                c.commit();
                return stashed;
            } catch (SQLException ex) {
                c.rollback();
                throw ex;
            } finally {
                try {
                    c.setAutoCommit(true);
                } catch (SQLException ignored) {
                }
            }
        } catch (SQLException ex) {
            throw new StorageException("depositToMailbox failed", ex);
        }
    }

    private int depositToMailboxInternal(Connection c, UUID player, List<ItemStack> items, int size) throws SQLException {
        Set<Integer> occupied = new HashSet<>();
        try (PreparedStatement ps = c.prepareStatement("SELECT slot FROM " + prefix
                + "mailbox_items WHERE player_uuid=? FOR UPDATE")) {
            ps.setString(1, player.toString());
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    occupied.add(rs.getInt(1));
                }
            }
        }
        List<Integer> free = freeSlots(size, occupied);
        List<ItemStack> leftover = new ArrayList<>();
        try (PreparedStatement ps = c.prepareStatement("INSERT INTO " + prefix
                + "mailbox_items (player_uuid, slot, item_data) VALUES (?,?,?) "
                + "ON DUPLICATE KEY UPDATE item_data=VALUES(item_data)")) {
            int index = 0;
            for (ItemStack item : items) {
                if (item == null || item.getType().isAir()) {
                    continue;
                }
                if (index >= free.size()) {
                    leftover.add(item);
                    continue;
                }
                ps.setString(1, player.toString());
                ps.setInt(2, free.get(index++));
                ps.setBytes(3, ItemSerializer.serialize(item));
                ps.addBatch();
            }
            ps.executeBatch();
        }
        if (leftover.isEmpty()) {
            return 0;
        }
        stashOverflowInternal(c, player, leftover);
        return leftover.size();
    }

    @Override
    public int depositRawAndCompleteOrder(UUID player, String orderId, List<byte[]> rawItems, int size) {
        try (Connection c = conn()) {
            c.setAutoCommit(false);
            try {
                // 物品落在邮箱里和订单变更是同一个事务：要么都生效，要么都回滚
                int stashed = depositRawToMailboxInternal(c, player, rawItems, size);
                String status = stashed > 0 ? "done_overflow" : "done";
                try (PreparedStatement ps = c.prepareStatement("UPDATE " + prefix
                        + "api_orders SET status=? WHERE order_id=?")) {
                    ps.setString(1, status);
                    ps.setString(2, orderId);
                    if (ps.executeUpdate() == 0) {
                        throw new SQLException("api order not found: " + orderId);
                    }
                }
                c.commit();
                return stashed;
            } catch (SQLException ex) {
                c.rollback();
                throw ex;
            } finally {
                try {
                    c.setAutoCommit(true);
                } catch (SQLException ignored) {
                }
            }
        } catch (SQLException ex) {
            throw new StorageException("depositRawAndCompleteOrder failed", ex);
        }
    }

    @Override
    public int depositRawToMailbox(UUID player, List<byte[]> rawItems, int size) {
        try (Connection c = conn()) {
            c.setAutoCommit(false);
            try {
                int stashed = depositRawToMailboxInternal(c, player, rawItems, size);
                c.commit();
                return stashed;
            } catch (SQLException ex) {
                c.rollback();
                throw ex;
            } finally {
                try {
                    c.setAutoCommit(true);
                } catch (SQLException ignored) {
                }
            }
        } catch (SQLException ex) {
            throw new StorageException("depositRawToMailbox failed", ex);
        }
    }

    /** 与 depositToMailboxInternal 同一套逻辑，区别只在写入的是调用方给的原始字节。 */
    private int depositRawToMailboxInternal(Connection c, UUID player, List<byte[]> rawItems, int size)
            throws SQLException {
        Set<Integer> occupied = new HashSet<>();
        try (PreparedStatement ps = c.prepareStatement("SELECT slot FROM " + prefix
                + "mailbox_items WHERE player_uuid=? FOR UPDATE")) {
            ps.setString(1, player.toString());
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    occupied.add(rs.getInt(1));
                }
            }
        }
        List<Integer> free = freeSlots(size, occupied);
        List<byte[]> leftover = new ArrayList<>();
        try (PreparedStatement ps = c.prepareStatement("INSERT INTO " + prefix
                + "mailbox_items (player_uuid, slot, item_data) VALUES (?,?,?) "
                + "ON DUPLICATE KEY UPDATE item_data=VALUES(item_data)")) {
            int index = 0;
            for (byte[] data : rawItems) {
                if (data == null || data.length == 0) {
                    continue;
                }
                if (index >= free.size()) {
                    leftover.add(data);
                    continue;
                }
                ps.setString(1, player.toString());
                ps.setInt(2, free.get(index++));
                ps.setBytes(3, data);
                ps.addBatch();
            }
            ps.executeBatch();
        }
        if (leftover.isEmpty()) {
            return 0;
        }
        stashOverflowRawInternal(c, player, leftover);
        return leftover.size();
    }

    private void stashOverflowRawInternal(Connection c, UUID player, List<byte[]> rawItems) throws SQLException {
        try (PreparedStatement ps = c.prepareStatement("INSERT INTO " + prefix
                + "mailbox_overflow (player_uuid, item_data, created_at) VALUES (?,?,?)")) {
            long now = System.currentTimeMillis();
            for (byte[] data : rawItems) {
                if (data == null || data.length == 0) {
                    continue;
                }
                ps.setString(1, player.toString());
                ps.setBytes(2, data);
                ps.setLong(3, now);
                ps.addBatch();
            }
            ps.executeBatch();
        }
    }

    private void stashOverflowInternal(Connection c, UUID player, List<ItemStack> items) throws SQLException {
        try (PreparedStatement ps = c.prepareStatement("INSERT INTO " + prefix
                + "mailbox_overflow (player_uuid, item_data, created_at) VALUES (?,?,?)")) {
            long now = System.currentTimeMillis();
            for (ItemStack item : items) {
                if (item == null || item.getType().isAir()) {
                    continue;
                }
                ps.setString(1, player.toString());
                ps.setBytes(2, ItemSerializer.serialize(item));
                ps.setLong(3, now);
                ps.addBatch();
            }
            ps.executeBatch();
        }
    }

    @Override
    public boolean insertApiOrder(ApiOrder order) {
        String sql = "INSERT INTO " + prefix + "api_orders (order_id, player_uuid, player_name, gift_id,"
                + " amount, slots_used, status, created_at) VALUES (?,?,?,?,?,?,?,?)";
        try (Connection c = conn(); PreparedStatement ps = c.prepareStatement(sql)) {
            ps.setString(1, order.orderId());
            ps.setString(2, order.playerUuid().toString());
            ps.setString(3, order.playerName());
            ps.setString(4, order.giftId());
            ps.setInt(5, order.amount());
            ps.setInt(6, order.slotsUsed());
            ps.setString(7, order.status());
            ps.setLong(8, order.createdAt());
            ps.executeUpdate();
            return true;
        } catch (SQLIntegrityConstraintViolationException duplicate) {
            return false;
        } catch (SQLException ex) {
            if (ex.getErrorCode() == 1062) {
                return false;
            }
            throw new StorageException("insertApiOrder failed", ex);
        }
    }

    @Override
    public ApiOrder getApiOrder(String orderId) {
        String sql = "SELECT order_id, player_uuid, player_name, gift_id, amount, slots_used, status,"
                + " created_at FROM " + prefix + "api_orders WHERE order_id=?";
        try (Connection c = conn(); PreparedStatement ps = c.prepareStatement(sql)) {
            ps.setString(1, orderId);
            try (ResultSet rs = ps.executeQuery()) {
                if (!rs.next()) {
                    return null;
                }
                UUID uuid;
                try {
                    uuid = UUID.fromString(rs.getString(2));
                } catch (IllegalArgumentException ex) {
                    return null;
                }
                return new ApiOrder(rs.getString(1), uuid, rs.getString(3), rs.getString(4),
                        rs.getInt(5), rs.getInt(6), rs.getString(7), rs.getLong(8));
            }
        } catch (SQLException ex) {
            throw new StorageException("getApiOrder failed", ex);
        }
    }

    @Override
    public void updateApiOrderStatus(String orderId, String status) {
        String sql = "UPDATE " + prefix + "api_orders SET status=? WHERE order_id=?";
        try (Connection c = conn(); PreparedStatement ps = c.prepareStatement(sql)) {
            ps.setString(1, status);
            ps.setString(2, orderId);
            ps.executeUpdate();
        } catch (SQLException ex) {
            throw new StorageException("updateApiOrderStatus failed", ex);
        }
    }

    @Override
    public int countMailboxOverflow(UUID player) {
        return countStacks("SELECT COUNT(*) FROM " + prefix + "mailbox_overflow WHERE player_uuid=?", player.toString());
    }

    @Override
    public int reclaimMailboxOverflow(UUID player, int size) {
        try (Connection c = conn()) {
            c.setAutoCommit(false);
            try {
                Set<Integer> occupied = new HashSet<>();
                try (PreparedStatement ps = c.prepareStatement("SELECT slot FROM " + prefix
                        + "mailbox_items WHERE player_uuid=? FOR UPDATE")) {
                    ps.setString(1, player.toString());
                    try (ResultSet rs = ps.executeQuery()) {
                        while (rs.next()) {
                            occupied.add(rs.getInt(1));
                        }
                    }
                }
                List<Integer> free = freeSlots(size, occupied);
                if (free.isEmpty()) {
                    c.rollback();
                    return 0;
                }
                Map<Long, byte[]> pending = new LinkedHashMap<>();
                try (PreparedStatement ps = c.prepareStatement("SELECT id, item_data FROM " + prefix
                        + "mailbox_overflow WHERE player_uuid=? ORDER BY id LIMIT 400")) {
                    ps.setString(1, player.toString());
                    try (ResultSet rs = ps.executeQuery()) {
                        while (rs.next()) {
                            pending.put(rs.getLong(1), rs.getBytes(2));
                        }
                    }
                }
                if (pending.isEmpty()) {
                    c.rollback();
                    return 0;
                }
                List<Long> moved = new ArrayList<>();
                try (PreparedStatement ps = c.prepareStatement("INSERT INTO " + prefix
                        + "mailbox_items (player_uuid, slot, item_data) VALUES (?,?,?) "
                        + "ON DUPLICATE KEY UPDATE item_data=VALUES(item_data)")) {
                    int index = 0;
                    for (Map.Entry<Long, byte[]> entry : pending.entrySet()) {
                        if (index >= free.size()) {
                            break;
                        }
                        ps.setString(1, player.toString());
                        ps.setInt(2, free.get(index++));
                        ps.setBytes(3, entry.getValue());
                        ps.addBatch();
                        moved.add(entry.getKey());
                    }
                    ps.executeBatch();
                }
                if (!moved.isEmpty()) {
                    StringBuilder sql = new StringBuilder("DELETE FROM " + prefix + "mailbox_overflow WHERE id IN (");
                    for (int i = 0; i < moved.size(); i++) {
                        sql.append(i == 0 ? "?" : ",?");
                    }
                    sql.append(")");
                    try (PreparedStatement ps = c.prepareStatement(sql.toString())) {
                        for (int i = 0; i < moved.size(); i++) {
                            ps.setLong(i + 1, moved.get(i));
                        }
                        ps.executeUpdate();
                    }
                }
                c.commit();
                return moved.size();
            } catch (SQLException ex) {
                c.rollback();
                throw ex;
            } finally {
                try {
                    c.setAutoCommit(true);
                } catch (SQLException ignored) {
                }
            }
        } catch (SQLException ex) {
            throw new StorageException("reclaimMailboxOverflow failed", ex);
        }
    }

    @Override
    public boolean markDailyClaim(UUID player, String date) {
        try (Connection c = conn()) {
            // 日期一律用数据库的 CURDATE()：多台子服即使时区不同也只看同一个“今天”
            try (PreparedStatement ps = c.prepareStatement("INSERT IGNORE INTO " + prefix
                    + "daily_claims (player_uuid, claim_date, claimed_at) VALUES (?,CURDATE(),?)")) {
                ps.setString(1, player.toString());
                ps.setLong(2, System.currentTimeMillis());
                if (ps.executeUpdate() > 0) {
                    return true;
                }
            }
            try (PreparedStatement ps = c.prepareStatement("UPDATE " + prefix
                    + "daily_claims SET claim_date=CURDATE(), claimed_at=? WHERE player_uuid=? AND claim_date<>CURDATE()")) {
                ps.setLong(1, System.currentTimeMillis());
                ps.setString(2, player.toString());
                return ps.executeUpdate() > 0;
            }
        } catch (SQLException ex) {
            throw new StorageException("markDailyClaim failed", ex);
        }
    }

    @Override
    public boolean rollbackDailyClaim(UUID player, String date) {
        try (Connection c = conn();
             PreparedStatement ps = c.prepareStatement("DELETE FROM " + prefix
                     + "daily_claims WHERE player_uuid=? AND claim_date=CURDATE()")) {
            ps.setString(1, player.toString());
            return ps.executeUpdate() > 0;
        } catch (SQLException ex) {
            throw new StorageException("rollbackDailyClaim failed", ex);
        }
    }

    @Override
    public Map<Integer, ItemStack> loadDailyRewardItems() {
        Map<Integer, ItemStack> out = new TreeMap<>();
        String sql = "SELECT slot, item_data FROM " + prefix + "daily_rewards ORDER BY slot";
        try (Connection c = conn(); PreparedStatement ps = c.prepareStatement(sql)) {
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    ItemStack item = ItemSerializer.deserialize(rs.getBytes(2));
                    if (item != null && !item.getType().isAir()) {
                        out.put(rs.getInt(1), item);
                    }
                }
            }
        } catch (SQLException ex) {
            throw new StorageException("loadDailyRewardItems failed", ex);
        }
        return out;
    }

    @Override
    public void saveDailyRewardItems(Map<Integer, ItemStack> items) {
        try (Connection c = conn()) {
            c.setAutoCommit(false);
            try {
                try (PreparedStatement ps = c.prepareStatement("DELETE FROM " + prefix + "daily_rewards")) {
                    ps.executeUpdate();
                }
                try (PreparedStatement ps = c.prepareStatement("INSERT INTO " + prefix
                        + "daily_rewards (slot, item_data) VALUES (?,?)")) {
                    for (Map.Entry<Integer, ItemStack> entry : items.entrySet()) {
                        ItemStack item = entry.getValue();
                        if (item == null || item.getType().isAir()) {
                            continue;
                        }
                        ps.setInt(1, entry.getKey());
                        ps.setBytes(2, ItemSerializer.serialize(item));
                        ps.addBatch();
                    }
                    ps.executeBatch();
                }
                c.commit();
            } catch (SQLException ex) {
                c.rollback();
                throw ex;
            } finally {
                try {
                    c.setAutoCommit(true);
                } catch (SQLException ignored) {
                }
            }
        } catch (SQLException ex) {
            throw new StorageException("saveDailyRewardItems failed", ex);
        }
    }

    @Override
    public MailboxBlock getPlayerMailboxBlock(UUID player, String serverId) {
        String sql = "SELECT world, x, y, z FROM " + prefix + "player_mailbox_blocks WHERE player_uuid=? AND server_id=?";
        try (Connection c = conn(); PreparedStatement ps = c.prepareStatement(sql)) {
            ps.setString(1, player.toString());
            ps.setString(2, serverId);
            try (ResultSet rs = ps.executeQuery()) {
                if (rs.next()) {
                    return new MailboxBlock(serverId, rs.getString(1), rs.getInt(2), rs.getInt(3), rs.getInt(4));
                }
            }
        } catch (SQLException ex) {
            throw new StorageException("getPlayerMailboxBlock failed", ex);
        }
        return null;
    }

    @Override
    public void savePlayerMailboxBlock(UUID player, String serverId, String world, int x, int y, int z) {
        String sql = "INSERT INTO " + prefix + "player_mailbox_blocks (player_uuid, server_id, world, x, y, z, created_at) "
                + "VALUES (?,?,?,?,?,?,?) ON DUPLICATE KEY UPDATE world=VALUES(world), x=VALUES(x), y=VALUES(y), z=VALUES(z)";
        try (Connection c = conn(); PreparedStatement ps = c.prepareStatement(sql)) {
            ps.setString(1, player.toString());
            ps.setString(2, serverId);
            ps.setString(3, world);
            ps.setInt(4, x);
            ps.setInt(5, y);
            ps.setInt(6, z);
            ps.setLong(7, System.currentTimeMillis());
            ps.executeUpdate();
        } catch (SQLException ex) {
            throw new StorageException("savePlayerMailboxBlock failed", ex);
        }
    }

    @Override
    public boolean deletePlayerMailboxBlock(UUID player, String serverId) {
        String sql = "DELETE FROM " + prefix + "player_mailbox_blocks WHERE player_uuid=? AND server_id=?";
        try (Connection c = conn(); PreparedStatement ps = c.prepareStatement(sql)) {
            ps.setString(1, player.toString());
            ps.setString(2, serverId);
            return ps.executeUpdate() > 0;
        } catch (SQLException ex) {
            throw new StorageException("deletePlayerMailboxBlock failed", ex);
        }
    }

    @Override
    public MailboxBlock getPublicMailboxBlock(String serverId) {
        String sql = "SELECT world, x, y, z FROM " + prefix + "mailbox_blocks WHERE server_id=?";
        try (Connection c = conn(); PreparedStatement ps = c.prepareStatement(sql)) {
            ps.setString(1, serverId);
            try (ResultSet rs = ps.executeQuery()) {
                if (rs.next()) {
                    return new MailboxBlock(serverId, rs.getString(1), rs.getInt(2), rs.getInt(3), rs.getInt(4));
                }
            }
        } catch (SQLException ex) {
            throw new StorageException("getPublicMailboxBlock failed", ex);
        }
        return null;
    }

    @Override
    public void savePublicMailboxBlock(String serverId, String world, int x, int y, int z) {
        String sql = "INSERT INTO " + prefix + "mailbox_blocks (server_id, world, x, y, z, created_at) "
                + "VALUES (?,?,?,?,?,?) ON DUPLICATE KEY UPDATE world=VALUES(world), x=VALUES(x), y=VALUES(y), z=VALUES(z)";
        try (Connection c = conn(); PreparedStatement ps = c.prepareStatement(sql)) {
            ps.setString(1, serverId);
            ps.setString(2, world);
            ps.setInt(3, x);
            ps.setInt(4, y);
            ps.setInt(5, z);
            ps.setLong(6, System.currentTimeMillis());
            ps.executeUpdate();
        } catch (SQLException ex) {
            throw new StorageException("savePublicMailboxBlock failed", ex);
        }
    }

    @Override
    public boolean deletePublicMailboxBlock(String serverId) {
        String sql = "DELETE FROM " + prefix + "mailbox_blocks WHERE server_id=?";
        try (Connection c = conn(); PreparedStatement ps = c.prepareStatement(sql)) {
            ps.setString(1, serverId);
            return ps.executeUpdate() > 0;
        } catch (SQLException ex) {
            throw new StorageException("deletePublicMailboxBlock failed", ex);
        }
    }
    @Override
    public boolean addMailContact(UUID owner, UUID contact, String contactName, String serverId) {
        String sql = "INSERT IGNORE INTO " + prefix + "mail_contacts (owner_uuid, contact_uuid, contact_name, server_id, added_at) "
                + "VALUES (?,?,?,?,?)";
        try (Connection c = conn(); PreparedStatement ps = c.prepareStatement(sql)) {
            ps.setString(1, owner.toString());
            ps.setString(2, contact.toString());
            ps.setString(3, contactName);
            ps.setString(4, serverId);
            ps.setLong(5, System.currentTimeMillis());
            return ps.executeUpdate() > 0;
        } catch (SQLException ex) {
            throw new StorageException("addMailContact failed", ex);
        }
    }

    @Override
    public List<MailContact> listMailContacts(UUID owner, String serverId) {
        String sql = "SELECT contact_uuid, contact_name FROM " + prefix + "mail_contacts "
                + "WHERE owner_uuid=? AND server_id=? ORDER BY added_at, contact_name";
        List<MailContact> out = new ArrayList<>();
        try (Connection c = conn(); PreparedStatement ps = c.prepareStatement(sql)) {
            ps.setString(1, owner.toString());
            ps.setString(2, serverId);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    UUID contact;
                    try {
                        contact = UUID.fromString(rs.getString(1));
                    } catch (IllegalArgumentException ex) {
                        continue;
                    }
                    out.add(new MailContact(contact, rs.getString(2)));
                }
            }
        } catch (SQLException ex) {
            throw new StorageException("listMailContacts failed", ex);
        }
        return out;
    }

    @Override
    public java.util.Set<String> listMailboxKeys(String serverId) {
        String sql = "SELECT CONCAT(world,':',x,':',y,':',z) FROM " + prefix + "player_mailbox_blocks WHERE server_id=? "
                + "UNION SELECT CONCAT(world,':',x,':',y,':',z) FROM " + prefix + "mailbox_blocks WHERE server_id=?";
        java.util.Set<String> out = new java.util.LinkedHashSet<>();
        try (Connection c = conn(); PreparedStatement ps = c.prepareStatement(sql)) {
            ps.setString(1, serverId);
            ps.setString(2, serverId);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    String key = rs.getString(1);
                    if (key != null) {
                        out.add(key);
                    }
                }
            }
        } catch (SQLException ex) {
            throw new StorageException("listMailboxKeys failed", ex);
        }
        return out;
    }

    @Override
    public List<UUID> findMailboxOwners(String serverId, String world, int x, int y, int z) {
        String sql = "SELECT player_uuid FROM " + prefix + "player_mailbox_blocks "
                + "WHERE server_id=? AND world=? AND x=? AND y=? AND z=?";
        List<UUID> out = new ArrayList<>();
        try (Connection c = conn(); PreparedStatement ps = c.prepareStatement(sql)) {
            ps.setString(1, serverId);
            ps.setString(2, world);
            ps.setInt(3, x);
            ps.setInt(4, y);
            ps.setInt(5, z);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    try {
                        out.add(UUID.fromString(rs.getString(1)));
                    } catch (IllegalArgumentException ignored) {
                        // 跳过脏数据
                    }
                }
            }
        } catch (SQLException ex) {
            throw new StorageException("findMailboxOwners failed", ex);
        }
        return out;
    }

    @Override
    public long addLinkMail(UUID recipient, UUID sender, String senderName, String serverId, String url) {
        String sql = "INSERT INTO " + prefix + "link_mails "
                + "(recipient_uuid, sender_uuid, sender_name, server_id, url, created_at) VALUES (?,?,?,?,?,?)";
        try (Connection c = conn();
             PreparedStatement ps = c.prepareStatement(sql, Statement.RETURN_GENERATED_KEYS)) {
            ps.setString(1, recipient.toString());
            ps.setString(2, sender.toString());
            ps.setString(3, senderName);
            ps.setString(4, serverId);
            ps.setString(5, url);
            ps.setLong(6, System.currentTimeMillis());
            ps.executeUpdate();
            try (ResultSet rs = ps.getGeneratedKeys()) {
                return rs.next() ? rs.getLong(1) : 0L;
            }
        } catch (SQLException ex) {
            throw new StorageException("addLinkMail failed", ex);
        }
    }

    @Override
    public List<LinkMail> listLinkMails(UUID recipient, String serverId) {
        // 邮箱本身是跨子服的（yz_mailbox_items 只按玩家 uuid 存），链接邮件同理不能按子服过滤，
        // 否则收件人在别的子服打开邮箱会看到空列表。server_id 只用于统计，不做可见性过滤。
        String sql = "SELECT id, sender_uuid, sender_name, url, created_at, read_at FROM " + prefix
                + "link_mails WHERE recipient_uuid=? ORDER BY created_at DESC, id DESC";
        List<LinkMail> out = new ArrayList<>();
        try (Connection c = conn(); PreparedStatement ps = c.prepareStatement(sql)) {
            ps.setString(1, recipient.toString());
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    UUID sender;
                    try {
                        sender = UUID.fromString(rs.getString("sender_uuid"));
                    } catch (RuntimeException ex) {
                        continue;
                    }
                    long readAt = rs.getLong("read_at");
                    out.add(new LinkMail(rs.getLong("id"), sender, rs.getString("sender_name"),
                            rs.getString("url"), rs.getLong("created_at"), !rs.wasNull() && readAt > 0));
                }
            }
        } catch (SQLException ex) {
            throw new StorageException("listLinkMails failed", ex);
        }
        return out;
    }

    @Override
    public boolean markLinkMailRead(long id, UUID recipient) {
        String sql = "UPDATE " + prefix + "link_mails SET read_at=? WHERE id=? AND recipient_uuid=? AND read_at IS NULL";
        try (Connection c = conn(); PreparedStatement ps = c.prepareStatement(sql)) {
            ps.setLong(1, System.currentTimeMillis());
            ps.setLong(2, id);
            ps.setString(3, recipient.toString());
            return ps.executeUpdate() > 0;
        } catch (SQLException ex) {
            throw new StorageException("markLinkMailRead failed", ex);
        }
    }

    @Override
    public int countLinkMailsSince(UUID sender, String serverId, long since) {
        String sql = "SELECT COUNT(*) FROM " + prefix + "link_mails WHERE sender_uuid=? AND server_id=? AND created_at>=?";
        try (Connection c = conn(); PreparedStatement ps = c.prepareStatement(sql)) {
            ps.setString(1, sender.toString());
            ps.setString(2, serverId);
            ps.setLong(3, since);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() ? rs.getInt(1) : 0;
            }
        } catch (SQLException ex) {
            throw new StorageException("countLinkMailsSince failed", ex);
        }
    }

    @Override
    public long createVideoCard(UUID owner, String serverId, String url, String title) {
        String sql = "INSERT INTO " + prefix + "video_cards "
                + "(owner_uuid, server_id, url, title, created_at) VALUES (?,?,?,?,?)";
        try (Connection c = conn();
             PreparedStatement ps = c.prepareStatement(sql, Statement.RETURN_GENERATED_KEYS)) {
            ps.setString(1, owner.toString());
            ps.setString(2, serverId);
            ps.setString(3, url);
            ps.setString(4, title == null ? "" : title);
            ps.setLong(5, System.currentTimeMillis());
            ps.executeUpdate();
            try (ResultSet rs = ps.getGeneratedKeys()) {
                if (rs.next()) {
                    return rs.getLong(1);
                }
            }
            throw new StorageException("createVideoCard returned no key");
        } catch (SQLException ex) {
            throw new StorageException("createVideoCard failed", ex);
        }
    }

    @Override
    public String takeVideoCard(long id, UUID user) {
        String update = "UPDATE " + prefix + "video_cards SET used_at=?, used_by=? "
                + "WHERE id=? AND used_at IS NULL";
        try (Connection c = conn()) {
            try (PreparedStatement ps = c.prepareStatement(update)) {
                ps.setLong(1, System.currentTimeMillis());
                ps.setString(2, user.toString());
                ps.setLong(3, id);
                if (ps.executeUpdate() == 0) {
                    return null;
                }
            }
            try (PreparedStatement ps = c.prepareStatement(
                    "SELECT url FROM " + prefix + "video_cards WHERE id=?")) {
                ps.setLong(1, id);
                try (ResultSet rs = ps.executeQuery()) {
                    return rs.next() ? rs.getString(1) : null;
                }
            }
        } catch (SQLException ex) {
            throw new StorageException("takeVideoCard failed", ex);
        }
    }

    @Override
    public int countVideoCardsSince(UUID owner, long since) {
        String sql = "SELECT COUNT(*) FROM " + prefix + "video_cards WHERE owner_uuid=? AND created_at>=?";
        try (Connection c = conn(); PreparedStatement ps = c.prepareStatement(sql)) {
            ps.setString(1, owner.toString());
            ps.setLong(2, since);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() ? rs.getInt(1) : 0;
            }
        } catch (SQLException ex) {
            throw new StorageException("countVideoCardsSince failed", ex);
        }
    }

    @Override
    public void saveItemTemplate(String code, ItemStack item) {
        byte[] data = ItemSerializer.serialize(item);
        String sql = "INSERT INTO " + prefix + "item_templates (code, item_data, created_at) "
                + "VALUES (?,?,?) ON DUPLICATE KEY UPDATE item_data=VALUES(item_data)";
        try (Connection c = conn(); PreparedStatement ps = c.prepareStatement(sql)) {
            ps.setString(1, code);
            ps.setBytes(2, data);
            ps.setLong(3, System.currentTimeMillis());
            ps.executeUpdate();
        } catch (SQLException ex) {
            throw new StorageException("saveItemTemplate failed", ex);
        }
    }

    @Override
    public ItemStack getItemTemplate(String code) {
        String sql = "SELECT item_data FROM " + prefix + "item_templates WHERE code=?";
        try (Connection c = conn(); PreparedStatement ps = c.prepareStatement(sql)) {
            ps.setString(1, code);
            try (ResultSet rs = ps.executeQuery()) {
                if (rs.next()) {
                    return ItemSerializer.deserialize(rs.getBytes(1));
                }
            }
        } catch (SQLException ex) {
            throw new StorageException("getItemTemplate failed", ex);
        }
        return null;
    }

    @Override
    public Map<String, ItemStack> listItemTemplates() {
        Map<String, ItemStack> out = new LinkedHashMap<>();
        String sql = "SELECT code, item_data FROM " + prefix + "item_templates ORDER BY code ASC";
        try (Connection c = conn(); PreparedStatement ps = c.prepareStatement(sql)) {
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    ItemStack item = ItemSerializer.deserialize(rs.getBytes(2));
                    if (item != null && !item.getType().isAir()) {
                        out.put(rs.getString(1), item);
                    }
                }
            }
        } catch (SQLException ex) {
            throw new StorageException("listItemTemplates failed", ex);
        }
        return out;
    }

    @Override
    public boolean deleteItemTemplate(String code) {
        String sql = "DELETE FROM " + prefix + "item_templates WHERE code=?";
        try (Connection c = conn(); PreparedStatement ps = c.prepareStatement(sql)) {
            ps.setString(1, code);
            return ps.executeUpdate() > 0;
        } catch (SQLException ex) {
            throw new StorageException("deleteItemTemplate failed", ex);
        }
    }
    // ------------------------------------------------------------ 礼物目录

    @Override
    public boolean saveGift(String giftId, String display, String serverId, List<ItemStack> items,
                            int maxItems) {
        int itemCount = 0;
        for (ItemStack item : items) {
            if (item != null && !item.getType().isAir()) {
                itemCount++;
            }
        }
        if (itemCount == 0 || itemCount > maxItems) {
            return false;
        }
        long now = System.currentTimeMillis();
        try (Connection c = conn()) {
            c.setAutoCommit(false);
            try {
                try (PreparedStatement ps = c.prepareStatement("INSERT INTO " + prefix
                        + "gifts (gift_id, display, server_id, created_at, updated_at)"
                        + " VALUES (?,?,?,?,?) ON DUPLICATE KEY UPDATE display=VALUES(display),"
                        + " server_id=VALUES(server_id), updated_at=VALUES(updated_at)")) {
                    ps.setString(1, giftId);
                    ps.setString(2, display);
                    ps.setString(3, serverId);
                    ps.setLong(4, now);
                    ps.setLong(5, now);
                    ps.executeUpdate();
                }
                try (PreparedStatement ps = c.prepareStatement(
                        "DELETE FROM " + prefix + "gift_items WHERE gift_id=?")) {
                    ps.setString(1, giftId);
                    ps.executeUpdate();
                }
                try (PreparedStatement ps = c.prepareStatement("INSERT INTO " + prefix
                        + "gift_items (gift_id, seq, item_data) VALUES (?,?,?)")) {
                    int seq = 0;
                    for (ItemStack item : items) {
                        if (item == null || item.getType().isAir()) {
                            continue;
                        }
                        ps.setString(1, giftId);
                        ps.setInt(2, seq++);
                        ps.setBytes(3, ItemSerializer.serialize(item));
                        ps.addBatch();
                    }
                    ps.executeBatch();
                }
                c.commit();
                return true;
            } catch (SQLException ex) {
                c.rollback();
                throw ex;
            } finally {
                try {
                    c.setAutoCommit(true);
                } catch (SQLException ignored) {
                }
            }
        } catch (SQLException ex) {
            throw new StorageException("saveGift failed", ex);
        }
    }

    @Override
    public boolean addGiftItem(String giftId, ItemStack item, int maxItems) {
        byte[] data = ItemSerializer.serialize(item);
        long now = System.currentTimeMillis();
        try (Connection c = conn()) {
            c.setAutoCommit(false);
            try {
                // 锁住礼物行，保证并发 add 不会写到同一个 seq
                boolean exists;
                try (PreparedStatement ps = c.prepareStatement(
                        "SELECT gift_id FROM " + prefix + "gifts WHERE gift_id=? FOR UPDATE")) {
                    ps.setString(1, giftId);
                    try (ResultSet rs = ps.executeQuery()) {
                        exists = rs.next();
                    }
                }
                if (!exists) {
                    c.rollback();
                    return false;
                }
                int count;
                int maxSeq;
                try (PreparedStatement ps = c.prepareStatement("SELECT COUNT(*), COALESCE(MAX(seq), -1)"
                        + " FROM " + prefix + "gift_items WHERE gift_id=?")) {
                    ps.setString(1, giftId);
                    try (ResultSet rs = ps.executeQuery()) {
                        rs.next();
                        count = rs.getInt(1);
                        maxSeq = rs.getInt(2);
                    }
                }
                if (count >= maxItems) {
                    c.rollback();
                    return false;
                }
                try (PreparedStatement ps = c.prepareStatement("INSERT INTO " + prefix
                        + "gift_items (gift_id, seq, item_data) VALUES (?,?,?)")) {
                    ps.setString(1, giftId);
                    ps.setInt(2, maxSeq + 1);
                    ps.setBytes(3, data);
                    ps.executeUpdate();
                }
                try (PreparedStatement ps = c.prepareStatement(
                        "UPDATE " + prefix + "gifts SET updated_at=? WHERE gift_id=?")) {
                    ps.setLong(1, now);
                    ps.setString(2, giftId);
                    ps.executeUpdate();
                }
                c.commit();
                return true;
            } catch (SQLException ex) {
                c.rollback();
                throw ex;
            } finally {
                try {
                    c.setAutoCommit(true);
                } catch (SQLException ignored) {
                }
            }
        } catch (SQLException ex) {
            throw new StorageException("addGiftItem failed", ex);
        }
    }

    @Override
    public List<Gift> listGifts() {
        List<Gift> out = new ArrayList<>();
        String sql = "SELECT g.gift_id, g.display, g.server_id, g.created_at, g.updated_at,"
                + " (SELECT COUNT(*) FROM " + prefix + "gift_items i WHERE i.gift_id=g.gift_id)"
                + " FROM " + prefix + "gifts g ORDER BY g.gift_id ASC";
        try (Connection c = conn(); PreparedStatement ps = c.prepareStatement(sql);
             ResultSet rs = ps.executeQuery()) {
            while (rs.next()) {
                out.add(mapGift(rs));
            }
        } catch (SQLException ex) {
            throw new StorageException("listGifts failed", ex);
        }
        return out;
    }

    @Override
    public Gift getGift(String giftId) {
        String sql = "SELECT g.gift_id, g.display, g.server_id, g.created_at, g.updated_at,"
                + " (SELECT COUNT(*) FROM " + prefix + "gift_items i WHERE i.gift_id=g.gift_id)"
                + " FROM " + prefix + "gifts g WHERE g.gift_id=?";
        try (Connection c = conn(); PreparedStatement ps = c.prepareStatement(sql)) {
            ps.setString(1, giftId);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() ? mapGift(rs) : null;
            }
        } catch (SQLException ex) {
            throw new StorageException("getGift failed", ex);
        }
    }

    private Gift mapGift(ResultSet rs) throws SQLException {
        return new Gift(rs.getString(1), rs.getString(2), rs.getString(3),
                rs.getLong(4), rs.getLong(5), rs.getInt(6));
    }

    @Override
    public List<byte[]> loadGiftItemData(String giftId) {
        List<byte[]> out = new ArrayList<>();
        String sql = "SELECT item_data FROM " + prefix + "gift_items WHERE gift_id=? ORDER BY seq ASC";
        try (Connection c = conn(); PreparedStatement ps = c.prepareStatement(sql)) {
            ps.setString(1, giftId);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    out.add(rs.getBytes(1));
                }
            }
        } catch (SQLException ex) {
            throw new StorageException("loadGiftItemData failed", ex);
        }
        return out;
    }

    @Override
    public boolean deleteGift(String giftId) {
        try (Connection c = conn()) {
            c.setAutoCommit(false);
            try {
                try (PreparedStatement ps = c.prepareStatement(
                        "DELETE FROM " + prefix + "gift_items WHERE gift_id=?")) {
                    ps.setString(1, giftId);
                    ps.executeUpdate();
                }
                int removed;
                try (PreparedStatement ps = c.prepareStatement(
                        "DELETE FROM " + prefix + "gifts WHERE gift_id=?")) {
                    ps.setString(1, giftId);
                    removed = ps.executeUpdate();
                }
                c.commit();
                return removed > 0;
            } catch (SQLException ex) {
                c.rollback();
                throw ex;
            } finally {
                try {
                    c.setAutoCommit(true);
                } catch (SQLException ignored) {
                }
            }
        } catch (SQLException ex) {
            throw new StorageException("deleteGift failed", ex);
        }
    }
}
