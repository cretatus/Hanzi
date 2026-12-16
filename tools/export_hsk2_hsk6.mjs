import fs from "node:fs/promises";
import { SpreadsheetFile, Workbook } from "@oai/artifact-tool";

const sourcePath = "C:/Projects/Hanzi/android/app/src/main/assets/system_catalog.json";
const outputDir = "C:/Projects/Hanzi/outputs/hsk2-hsk6-words";
const outputPath = `${outputDir}/HSK-2_до_HSK-6_слова.xlsx`;
const source = JSON.parse(await fs.readFile(sourcePath, "utf8")).sets;
const dictionaries = source.filter(({ name }) => /^HSK-[2-6]$/.test(name)).map(set => ({
  ...set, cards: set.cards.map(card => ({ ...card, translation: card.translations.ru ?? card.translation })),
}));

const workbook = Workbook.create();
const summary = workbook.worksheets.add("Сводка");
summary.showGridLines = false;
summary.mergeCells("A1:D1");
summary.getRange("A1").values = [["Словари Hanzi: HSK-2 — HSK-6"]];
summary.getRange("A2:D2").values = [["Источник", "Встроенный каталог system_catalog.json", "Всего слов", dictionaries.reduce((sum, item) => sum + item.cards.length, 0)]];
summary.getRange("A4:D4").values = [["Уровень", "Количество слов", "Описание набора", "Лист"]];
summary.getRange("A5:D9").values = dictionaries.map((item) => [item.name, item.cards.length, item.description, item.name]);
summary.getRange("A1:D1").format = {
  fill: "#9D2933",
  font: { bold: true, color: "#FFFFFF", size: 16 },
  horizontalAlignment: "center",
  verticalAlignment: "center",
};
summary.getRange("A2:D2").format = {
  fill: "#F6E7E8",
  font: { bold: true, color: "#4A1D22" },
  wrapText: true,
};
summary.getRange("A4:D4").format = {
  fill: "#D9A441",
  font: { bold: true, color: "#1F1F1F" },
  horizontalAlignment: "center",
};
summary.getRange("A4:D9").format.borders = { preset: "inside", style: "thin", color: "#E6D6B3" };
summary.getRange("A4:D9").format.borders = { preset: "outside", style: "thin", color: "#A97820" };
summary.getRange("A1:D1").format.rowHeight = 28;
summary.getRange("A2:D2").format.rowHeight = 26;
summary.getRange("A:A").format.columnWidth = 16;
summary.getRange("B:B").format.columnWidth = 18;
summary.getRange("C:C").format.columnWidth = 48;
summary.getRange("D:D").format.columnWidth = 14;
summary.freezePanes.freezeRows(4);
summary.tables.add("A4:D9", true, "SummaryTable");

for (const dictionary of dictionaries) {
  const sheet = workbook.worksheets.add(dictionary.name);
  sheet.showGridLines = false;
  sheet.mergeCells("A1:D1");
  sheet.getRange("A1").values = [[`${dictionary.name} — словарь Hanzi`]];
  sheet.mergeCells("A2:D2");
  sheet.getRange("A2").values = [[`${dictionary.description}. Всего слов: ${dictionary.cards.length}.`]];
  sheet.getRange("A3:D3").values = [["№", "Иероглифы", "Пиньинь", "Перевод"]];
  sheet.getRangeByIndexes(3, 0, dictionary.cards.length, 4).values = dictionary.cards.map((card, index) => [
    index + 1,
    card.hanzi,
    card.pinyin,
    card.translation,
  ]);
  sheet.getRange("A1:D1").format = {
    fill: "#9D2933",
    font: { bold: true, color: "#FFFFFF", size: 15 },
    horizontalAlignment: "center",
    verticalAlignment: "center",
  };
  sheet.getRange("A2:D2").format = {
    fill: "#F6E7E8",
    font: { italic: true, color: "#4A1D22" },
    wrapText: true,
  };
  sheet.getRange("A3:D3").format = {
    fill: "#D9A441",
    font: { bold: true, color: "#1F1F1F" },
    horizontalAlignment: "center",
    verticalAlignment: "center",
  };
  const tableRange = `A3:D${dictionary.cards.length + 3}`;
  sheet.getRange(tableRange).format.borders = { preset: "inside", style: "thin", color: "#EFE6D2" };
  sheet.getRange(tableRange).format.wrapText = true;
  sheet.getRange("A1:D1").format.rowHeight = 28;
  sheet.getRange("A2:D2").format.rowHeight = 24;
  sheet.getRange("A:A").format.columnWidth = 8;
  sheet.getRange("B:B").format.columnWidth = 18;
  sheet.getRange("C:C").format.columnWidth = 22;
  sheet.getRange("D:D").format.columnWidth = 62;
  sheet.freezePanes.freezeRows(3);
  sheet.freezePanes.freezeColumns(1);
  sheet.tables.add(tableRange, true, `Words_${dictionary.name.replace("-", "_")}`);
}

const summaryCheck = await workbook.inspect({
  kind: "table",
  range: "Сводка!A1:D9",
  include: "values,formulas",
  tableMaxRows: 12,
  tableMaxCols: 6,
});
console.log(summaryCheck.ndjson);

const errors = await workbook.inspect({
  kind: "match",
  searchTerm: "#REF!|#DIV/0!|#VALUE!|#NAME\\?|#N/A",
  options: { useRegex: true, maxResults: 50 },
  summary: "formula error scan",
});
console.log(errors.ndjson);

await fs.mkdir(outputDir, { recursive: true });
for (const dictionary of dictionaries) {
  const preview = await workbook.render({
    sheetName: dictionary.name,
    range: "A1:D18",
    scale: 1.25,
    format: "png",
  });
  await fs.writeFile(`${outputDir}/${dictionary.name}_preview.png`, new Uint8Array(await preview.arrayBuffer()));
}
const summaryPreview = await workbook.render({ sheetName: "Сводка", range: "A1:D9", scale: 1.25, format: "png" });
await fs.writeFile(`${outputDir}/Сводка_preview.png`, new Uint8Array(await summaryPreview.arrayBuffer()));

const output = await SpreadsheetFile.exportXlsx(workbook);
await output.save(outputPath);
console.log(JSON.stringify({ outputPath, totalWords: dictionaries.reduce((sum, item) => sum + item.cards.length, 0) }));
