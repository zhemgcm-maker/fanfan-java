import fs from 'node:fs';
import path from 'node:path';

const root = path.resolve('mysql-only/init');
const dishes = JSON.parse(
  fs.readFileSync('backend/src/main/resources/data/dishes.json', 'utf8')
);
const shopsRoot = JSON.parse(
  fs.readFileSync('backend/src/main/resources/data/shops.json', 'utf8')
);
const shops = Array.isArray(shopsRoot) ? shopsRoot : shopsRoot.shops;

const sqlText = value => {
  if (value === null || value === undefined) return 'NULL';
  return "'" + String(value)
    .replaceAll('\\', '\\\\')
    .replaceAll("'", "''")
    .replaceAll('\u0000', '') + "'";
};

const write = (name, lines) => {
  fs.writeFileSync(path.join(root, name), lines.join('\n') + '\n', 'utf8');
};

const dishRows = dishes.map(d =>
  `(${sqlText(d.id)},${sqlText(d.name)},${sqlText(d.cat)},${sqlText(d.role)},` +
  `${sqlText(d.cui)},${Number(d.price) || 0},${Number(d.spicy) || 0},` +
  `${sqlText(JSON.stringify(d.tags || []))},${sqlText(JSON.stringify(d.alg || []))},` +
  `${sqlText(d.desc)},${Number(d.hot) || 0})`
);
write('03-dishes.sql', [
  'USE fanfan_java;',
  'INSERT INTO dishes (id,name,cat,role,cui,price,spicy,tags_json,alg_json,description,hot) VALUES',
  dishRows.join(',\n') + ';'
]);

const shopRows = shops.map(s =>
  `(${sqlText(s.id)},${sqlText(s.name)},${sqlText(s.city)},${sqlText(s.place)},` +
  `${sqlText(s.campus)},${sqlText(s.canteen)},${sqlText(s.stall)},${sqlText(s.floor)},` +
  `${sqlText(s.cuisine)},${Number(s.avg) || 0},${sqlText(s.scope)},${sqlText(s.amapId)},` +
  `${sqlText(s.confidence)},${sqlText(s.source)},${sqlText(s.collectedAt)})`
);
write('04-shops.sql', [
  'USE fanfan_java;',
  'INSERT INTO shops (id,name,city,place,campus,canteen,stall,floor,cuisine,avg,scope,amap_id,confidence,source,collected_at) VALUES',
  shopRows.join(',\n') + ';'
]);

const menuRows = [];
for (const shop of shops) {
  for (const item of shop.menu || []) {
    menuRows.push(
      `(${sqlText(shop.id)},${sqlText(item.dishId)},${sqlText(item.name)},` +
      `${Number(item.price) || 0},${sqlText(item.cat)})`
    );
  }
}
write('05-shop-menu.sql', [
  'USE fanfan_java;',
  'INSERT INTO shop_menu_items (shop_id,dish_id,name,price,category) VALUES',
  menuRows.join(',\n') + ';'
]);

console.log('generated', {
  dishes: dishRows.length,
  shops: shopRows.length,
  menuItems: menuRows.length
});
