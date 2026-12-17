# Room schema

`com.growtharchive.data.ArchiveDatabase/` 中的 1–4.json 由 Room 2.6.1 和 KAPT 生成。v1、v2 来自 `verification/*-schema-source` 留存的旧实体及 DAO。v3 由现有三组实体和移除 v4 `restore_state` 后的数据库定义编译，并与 `MIGRATION_2_3` 对照。v4 由主工程生成。

`SchemaV1Test` 从三个旧版本分别执行迁移并校验 v4 schema、旧数据和外键。SQL 级旧记录及全表恢复回归另见 `verification/m8-test-*.log`。
