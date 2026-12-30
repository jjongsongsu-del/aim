export type JdbcProfile = {
  id: string;
  name: string;
  vendor: string;
  className: string;
  category: string;
  port: number;
  template: string;
  preset: boolean;
};

// Shared driver classes can serve several products. Prefer the primary catalog entry
// for new connections, while keeping all distinct settings available to the editor.
const primary = new Set([
  "postgres-jdbc", "mysql8", "mysql5", "microsoft", "db2", "cubrid_jdbc",
  "h2_server", "jtds", "sybase_jconn", "iotdb", "tdengine", "apache_hive2", "com_clickhouse",
]);

export function sameSettings(left: JdbcProfile, right: JdbcProfile) {
  return left.name === right.name && left.vendor === right.vendor &&
    left.category === right.category && left.port === right.port && left.template === right.template;
}

export function settingsForClass(profiles: JdbcProfile[], className: string) {
  if (!className) return [];
  const canonical = className === "oracle.jdbc.driver.OracleDriver" ? "oracle.jdbc.OracleDriver" : className;
  const rank = (p: JdbcProfile) => {
    if (p.className !== className) return 4;
    if (primary.has(p.id)) return 0;
    if (!p.preset) return 3;
    return p.template.includes("{host}") && p.port > 0 ? 1 : 2;
  };
  const matches = profiles.filter(p =>
    (p.className === className || p.className === canonical) && p.template.startsWith("jdbc:")
  ).sort((a,b) => rank(a) - rank(b) || a.id.localeCompare(b.id));
  const result: JdbcProfile[] = [];
  for (const match of matches) {
    if (!result.some(p => sameSettings(p, match))) result.push(match);
  }
  return result;
}
