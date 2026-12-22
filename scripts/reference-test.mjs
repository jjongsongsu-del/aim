import assert from "node:assert/strict";
export async function testReferences(send, writer, admin) {
  const config = { group: "업무", name: "검증사전", enabled: true };
  await send("references/book", config, writer, 403);
  await send("references?manage=true", null, writer, 403);
  const book = await send("references/book", config, admin);
  const search = async (kind) =>
    (await send("references/search?kind=" + kind + "&q=고객&book=" + book))
      .rows;
  for (const kind of ["WORD", "TERM", "DOMAIN", "CODE"]) {
    const row = {
      kind,
      book,
      name: "고객",
      description: kind,
      english: "Customer",
      abbr: "CUST",
      enabled: true,
    };
    await send("references/entry", row, writer, 403);
    const id = await send("references/entry", row, admin);
    assert.deepEqual(
      (await search(kind)).map((e) => e.description),
      [kind],
    );
    await send("references/entry", { ...row, id, enabled: false }, admin);
    assert.equal((await search(kind)).length, 0);
    await send("references/entry", { ...row, id, description: "수정" }, admin);
    assert.equal((await search(kind))[0].description, "수정");
  }
  await send("references/book", { ...config, id: book, enabled: false }, admin);
  assert.equal((await search("WORD")).length, 0);
  console.log(
    "PASS reference dictionary access, four kinds, editing and visibility",
  );
}
