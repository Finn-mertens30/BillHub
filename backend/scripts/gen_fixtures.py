"""生成样例账单（字段结构参照微信/支付宝真实导出格式）。

产出：
  backend/src/test/resources/fixtures/wechat_202406.csv   (UTF-8 带 BOM)
  backend/src/test/resources/fixtures/wechat_202406.xlsx  (极简 xlsx，模拟微信新版导出的表格账单)
  backend/src/test/resources/fixtures/alipay_202406.csv   (GB18030)
  samples/ 下同样四个文件（供 curl 手工联调 / 前端导入演示）
"""
from __future__ import annotations

import csv
import io
import zipfile
from pathlib import Path
from xml.sax.saxutils import escape

BACKEND = Path(__file__).resolve().parents[1]
FIXTURES = BACKEND / "src" / "test" / "resources" / "fixtures"
SAMPLES = BACKEND.parent / "samples"

WECHAT_PREAMBLE = [
    "微信支付账单明细",
    "微信昵称：[小明]",
    "起始时间：[2024-06-01 00:00:00] 终止时间：[2024-06-30 23:59:59]",
    "导出类型：[全部]",
    "导出时间：[2024-07-01 10:00:00]",
    "",
    "共8笔记录",
    "收入：1笔 200.00元",
    "支出：6笔 890.30元",
    "中性交易：1笔 500.00元",
    "注：本明细仅供个人对账使用",
    "----------------------微信支付账单明细列表--------------------",
]
WECHAT_HEADER = ["交易时间", "交易类型", "交易对方", "商品", "收/支", "金额(元)", "支付方式", "当前状态", "交易单号", "商户单号", "备注"]
WECHAT_ROWS = [
    ["2024-06-03 08:12:30", "商户消费", "瑞幸咖啡(中关村店)", "生椰拿铁", "支出", "¥18.00", "零钱", "支付成功", "4200002201202406030000000001", "1000000001", "/"],
    ["2024-06-05 12:40:05", "商户消费", "美团外卖", "黄焖鸡套餐,含配送费", "支出", "¥32.50", "零钱", "支付成功", "4200002201202406050000000002", "1000000002", "/"],
    ["2024-06-07 09:00:00", "转账", "张三", "/", "收入", "¥200.00", "/", "已收钱", "1000050001202406070000000003", "/", "还饭钱"],
    ["2024-06-10 20:15:44", "商户消费", "京东商城", "机械键盘", "支出", "¥399.00", "招商银行(1234)", "支付成功", "4200002201202406100000000004", "1000000004", "/"],
    ["2024-06-15 07:30:00", "零钱提现", "招商银行(1234)", "/", "不计收支", "¥500.00", "零钱", "已到账", "1000050001202406150000000005", "/", "/"],
    ["2024-06-18 13:20:10", "商户消费", "滴滴出行", "快车-回家", "支出", "¥26.80", "零钱", "支付成功", "4200002201202406180000000006", "1000000006", "/"],
    ["2024-06-22 19:05:33", "商户消费", "网易云音乐", "黑胶VIP会员", "支出", "¥15.00", "零钱", "支付成功", "4200002201202406220000000007", "1000000007", "/"],
    ["2024-06-28 10:02:11", "商户消费", "京东商城", "机械键盘", "支出", "¥399.00", "零钱", "已全额退款", "4200002201202406280000000008", "1000000008", "/"],
]

ALIPAY_HEADER = ["交易时间", "交易分类", "交易对方", "对方账号", "商品说明", "收/支", "金额", "收/付款方式", "交易状态", "交易订单号", "商家订单号", "备注", ""]
ALIPAY_ROWS = [
    ["2024-06-02 09:10:00", "餐饮美食", "星巴克咖啡", "", "燕麦拿铁", "支出", "33.00", "余额宝", "交易成功", "2024060222001400000000000001", "", "", ""],
    ["2024-06-06 18:30:12", "日用百货", "盒马鲜生", "", "食材采购", "支出", "128.60", "花呗", "交易成功", "2024060622001400000000000002", "", "", ""],
    ["2024-06-09 11:00:00", "交通出行", "高德打车", "", "打车", "支出", "21.50", "余额宝", "交易成功", "2024060922001400000000000003", "", "", ""],
    ["2024-06-12 15:45:30", "投资理财", "余额宝", "", "转入", "不计收支", "1000.00", "余额", "交易成功", "2024061222001400000000000004", "", "", ""],
    ["2024-06-16 10:05:00", "退款", "盒马鲜生", "", "食材采购", "收入", "28.60", "花呗", "退款成功", "2024061622001400000000000005", "", "", ""],
    ["2024-06-21 21:00:00", "充值缴费", "中国移动", "", "话费充值", "支出", "50.00", "余额宝", "交易成功", "2024062122001400000000000006", "", "", ""],
    ["2024-06-25 08:00:00", "转账红包", "李四", "", "转账", "收入", "100.00", "余额", "交易成功", "2024062522001400000000000007", "", "", ""],
]


def render_wechat() -> bytes:
    out = io.StringIO()
    for line in WECHAT_PREAMBLE:
        out.write(line + "," * 10 + "\n")
    writer = csv.writer(out, lineterminator="\n")
    writer.writerow(WECHAT_HEADER)
    writer.writerows(WECHAT_ROWS)
    return b"\xef\xbb\xbf" + out.getvalue().encode("utf-8")


def render_alipay() -> bytes:
    out = io.StringIO()
    out.write("支付宝交易明细查询\n")
    out.write("账号：[demo@example.com]\n")
    out.write("起始日期：[2024-06-01 00:00:00]    终止日期：[2024-06-30 23:59:59]\n")
    out.write("---------------------------------交易记录明细列表------------------------------------\n")
    writer = csv.writer(out, lineterminator="\n")
    writer.writerow(ALIPAY_HEADER)
    writer.writerows(ALIPAY_ROWS)
    out.write("---------------------------------交易记录明细列表结束---------------------------------\n")
    return out.getvalue().encode("gb18030")


def _col_letter(index: int) -> str:
    letters = ""
    n = index + 1
    while n:
        n, rem = divmod(n - 1, 26)
        letters = chr(65 + rem) + letters
    return letters


def render_xlsx(rows: list[list[str]]) -> bytes:
    """生成极简 xlsx（单 sheet，inlineStr 字符串单元格），足够被 Excel / POI 正常读取。"""
    sheet_rows = []
    for r_idx, row in enumerate(rows, start=1):
        cells = []
        for c_idx, value in enumerate(row):
            if value is None or value == "":
                continue
            cells.append(
                f'<c r="{_col_letter(c_idx)}{r_idx}" t="inlineStr"><is><t xml:space="preserve">{escape(str(value))}</t></is></c>'
            )
        sheet_rows.append(f'<row r="{r_idx}">{"".join(cells)}</row>')
    sheet_xml = (
        '<?xml version="1.0" encoding="UTF-8" standalone="yes"?>'
        '<worksheet xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main"><sheetData>'
        + "".join(sheet_rows)
        + "</sheetData></worksheet>"
    )
    content_types = (
        '<?xml version="1.0" encoding="UTF-8" standalone="yes"?>'
        '<Types xmlns="http://schemas.openxmlformats.org/package/2006/content-types">'
        '<Default Extension="rels" ContentType="application/vnd.openxmlformats-package.relationships+xml"/>'
        '<Default Extension="xml" ContentType="application/xml"/>'
        '<Override PartName="/xl/workbook.xml" ContentType="application/vnd.openxmlformats-officedocument.spreadsheetml.sheet.main+xml"/>'
        '<Override PartName="/xl/worksheets/sheet1.xml" ContentType="application/vnd.openxmlformats-officedocument.spreadsheetml.worksheet+xml"/>'
        "</Types>"
    )
    root_rels = (
        '<?xml version="1.0" encoding="UTF-8" standalone="yes"?>'
        '<Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships">'
        '<Relationship Id="rId1" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/officeDocument" Target="xl/workbook.xml"/>'
        "</Relationships>"
    )
    workbook = (
        '<?xml version="1.0" encoding="UTF-8" standalone="yes"?>'
        '<workbook xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main" '
        'xmlns:r="http://schemas.openxmlformats.org/officeDocument/2006/relationships">'
        '<sheets><sheet name="账单明细" sheetId="1" r:id="rId1"/></sheets></workbook>'
    )
    workbook_rels = (
        '<?xml version="1.0" encoding="UTF-8" standalone="yes"?>'
        '<Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships">'
        '<Relationship Id="rId1" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/worksheet" Target="worksheets/sheet1.xml"/>'
        "</Relationships>"
    )
    buf = io.BytesIO()
    with zipfile.ZipFile(buf, "w", zipfile.ZIP_DEFLATED) as zf:
        zf.writestr("[Content_Types].xml", content_types)
        zf.writestr("_rels/.rels", root_rels)
        zf.writestr("xl/workbook.xml", workbook)
        zf.writestr("xl/_rels/workbook.xml.rels", workbook_rels)
        zf.writestr("xl/worksheets/sheet1.xml", sheet_xml)
    return buf.getvalue()


def render_wechat_xlsx() -> bytes:
    rows: list[list[str]] = [[line] for line in WECHAT_PREAMBLE]
    rows.append(WECHAT_HEADER)
    rows.extend(WECHAT_ROWS)
    return render_xlsx(rows)


def main() -> None:
    FIXTURES.mkdir(parents=True, exist_ok=True)
    SAMPLES.mkdir(parents=True, exist_ok=True)
    for directory in (FIXTURES, SAMPLES):
        (directory / "wechat_202406.csv").write_bytes(render_wechat())
        (directory / "wechat_202406.xlsx").write_bytes(render_wechat_xlsx())
        (directory / "alipay_202406.csv").write_bytes(render_alipay())
    print(f"written: {FIXTURES} & {SAMPLES}")


if __name__ == "__main__":
    main()
