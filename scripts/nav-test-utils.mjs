export async function openMenu(page, group = "표준사전관리") {
  const trigger = page.locator("header nav").getByRole("button", {name: group, exact: true});
  // Move away first when the preceding action clicked this same trigger.
  if (await trigger.evaluate(el => el.matches(":hover") && el.getAttribute("aria-expanded")==="false"))
    await page.mouse.move(6,110);
  await trigger.hover();
  const panel = page.getByRole("group", {name: group+" 하위 메뉴", exact: true});
  await panel.waitFor();
  return panel;
}
export async function chooseMenu(page, name, group) {
  const panel = await openMenu(page, group);
  await panel.getByRole("button", {name, exact: true}).click();
  await panel.waitFor({state:"hidden"});
}
