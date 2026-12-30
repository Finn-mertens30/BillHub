package com.billhub.category;

import java.util.List;

/**
 * 预置分类（两级）与种子规则（priority=100，关键词命中商户/商品/备注任一字段）。
 * 修改这里即可调整默认账本结构；种子只在 categories 表为空时灌入一次。
 */
final class SeedData {

    private SeedData() {
    }

    record SeedCategory(String name, String kind, String parent, int sort) {
    }

    record SeedRule(String keyword, String category) {
    }

    static final List<SeedCategory> CATEGORIES = List.of(
            // ---- 支出一级 ----
            new SeedCategory("餐饮", "expense", null, 10),
            new SeedCategory("交通", "expense", null, 20),
            new SeedCategory("购物", "expense", null, 30),
            new SeedCategory("日用百货", "expense", null, 40),
            new SeedCategory("居住", "expense", null, 50),
            new SeedCategory("通讯", "expense", null, 60),
            new SeedCategory("娱乐", "expense", null, 70),
            new SeedCategory("医疗健康", "expense", null, 80),
            new SeedCategory("学习", "expense", null, 90),
            new SeedCategory("人情往来", "expense", null, 100),
            new SeedCategory("其他支出", "expense", null, 110),
            // ---- 支出一级的子级 ----
            new SeedCategory("外卖", "expense", "餐饮", 1),
            new SeedCategory("咖啡茶饮", "expense", "餐饮", 2),
            new SeedCategory("堂食", "expense", "餐饮", 3),
            new SeedCategory("打车", "expense", "交通", 1),
            new SeedCategory("公共交通", "expense", "交通", 2),
            new SeedCategory("网购", "expense", "购物", 1),
            new SeedCategory("数码", "expense", "购物", 2),
            // ---- 收入 ----
            new SeedCategory("工资", "income", null, 10),
            new SeedCategory("退款", "income", null, 20),
            new SeedCategory("理财收益", "income", null, 30),
            new SeedCategory("转账收入", "income", null, 40),
            new SeedCategory("其他收入", "income", null, 50)
    );

    static final List<SeedRule> RULES = List.of(
            // 餐饮
            new SeedRule("美团外卖", "外卖"),
            new SeedRule("饿了么", "外卖"),
            new SeedRule("瑞幸", "咖啡茶饮"),
            new SeedRule("星巴克", "咖啡茶饮"),
            new SeedRule("库迪", "咖啡茶饮"),
            new SeedRule("喜茶", "咖啡茶饮"),
            new SeedRule("奈雪的茶", "咖啡茶饮"),
            new SeedRule("蜜雪冰城", "咖啡茶饮"),
            new SeedRule("霸王茶姬", "咖啡茶饮"),
            new SeedRule("咖啡", "咖啡茶饮"),
            new SeedRule("奶茶", "咖啡茶饮"),
            new SeedRule("餐厅", "堂食"),
            new SeedRule("餐饮", "堂食"),
            new SeedRule("火锅", "堂食"),
            new SeedRule("烧烤", "堂食"),
            new SeedRule("麦当劳", "堂食"),
            new SeedRule("肯德基", "堂食"),
            new SeedRule("必胜客", "堂食"),
            new SeedRule("海底捞", "堂食"),
            new SeedRule("面馆", "堂食"),
            new SeedRule("食堂", "堂食"),
            new SeedRule("饭店", "堂食"),
            new SeedRule("小吃", "堂食"),
            // 交通
            new SeedRule("滴滴", "打车"),
            new SeedRule("高德打车", "打车"),
            new SeedRule("曹操出行", "打车"),
            new SeedRule("T3出行", "打车"),
            new SeedRule("打车", "打车"),
            new SeedRule("出租车", "打车"),
            new SeedRule("地铁", "公共交通"),
            new SeedRule("公交", "公共交通"),
            new SeedRule("一卡通", "公共交通"),
            new SeedRule("12306", "公共交通"),
            new SeedRule("铁路", "公共交通"),
            new SeedRule("航空", "公共交通"),
            new SeedRule("机票", "公共交通"),
            // 购物
            new SeedRule("淘宝", "网购"),
            new SeedRule("天猫", "网购"),
            new SeedRule("京东", "网购"),
            new SeedRule("拼多多", "网购"),
            new SeedRule("唯品会", "网购"),
            new SeedRule("得物", "网购"),
            new SeedRule("抖音商城", "网购"),
            new SeedRule("苏宁", "网购"),
            new SeedRule("苹果", "数码"),
            new SeedRule("Apple", "数码"),
            new SeedRule("小米", "数码"),
            new SeedRule("华为", "数码"),
            new SeedRule("数码", "数码"),
            new SeedRule("键盘", "数码"),
            new SeedRule("耳机", "数码"),
            new SeedRule("显示器", "数码"),
            // 日用百货
            new SeedRule("超市", "日用百货"),
            new SeedRule("便利店", "日用百货"),
            new SeedRule("盒马", "日用百货"),
            new SeedRule("永辉", "日用百货"),
            new SeedRule("沃尔玛", "日用百货"),
            new SeedRule("山姆", "日用百货"),
            new SeedRule("屈臣氏", "日用百货"),
            new SeedRule("名创优品", "日用百货"),
            new SeedRule("7-11", "日用百货"),
            new SeedRule("罗森", "日用百货"),
            // 居住
            new SeedRule("房租", "居住"),
            new SeedRule("物业", "居住"),
            new SeedRule("水费", "居住"),
            new SeedRule("电费", "居住"),
            new SeedRule("燃气", "居住"),
            new SeedRule("贝壳", "居住"),
            new SeedRule("自如", "居住"),
            new SeedRule("链家", "居住"),
            // 通讯
            new SeedRule("话费", "通讯"),
            new SeedRule("中国移动", "通讯"),
            new SeedRule("中国联通", "通讯"),
            new SeedRule("中国电信", "通讯"),
            new SeedRule("宽带", "通讯"),
            new SeedRule("流量", "通讯"),
            // 娱乐
            new SeedRule("网易云音乐", "娱乐"),
            new SeedRule("QQ音乐", "娱乐"),
            new SeedRule("腾讯视频", "娱乐"),
            new SeedRule("爱奇艺", "娱乐"),
            new SeedRule("优酷", "娱乐"),
            new SeedRule("哔哩哔哩", "娱乐"),
            new SeedRule("游戏", "娱乐"),
            new SeedRule("Steam", "娱乐"),
            new SeedRule("电影", "娱乐"),
            new SeedRule("猫眼", "娱乐"),
            new SeedRule("淘票票", "娱乐"),
            new SeedRule("会员", "娱乐"),
            new SeedRule("VIP", "娱乐"),
            new SeedRule("KTV", "娱乐"),
            new SeedRule("剧本杀", "娱乐"),
            // 医疗健康
            new SeedRule("药店", "医疗健康"),
            new SeedRule("药房", "医疗健康"),
            new SeedRule("医院", "医疗健康"),
            new SeedRule("挂号", "医疗健康"),
            new SeedRule("体检", "医疗健康"),
            new SeedRule("诊所", "医疗健康"),
            new SeedRule("医保", "医疗健康"),
            // 学习
            new SeedRule("得到", "学习"),
            new SeedRule("知乎", "学习"),
            new SeedRule("极客时间", "学习"),
            new SeedRule("课程", "学习"),
            new SeedRule("书店", "学习"),
            new SeedRule("图书", "学习"),
            new SeedRule("当当", "学习"),
            new SeedRule("培训", "学习"),
            new SeedRule("学费", "学习"),
            // 人情往来
            new SeedRule("红包", "人情往来"),
            new SeedRule("礼金", "人情往来"),
            new SeedRule("份子钱", "人情往来"),
            new SeedRule("随礼", "人情往来"),
            // 收入类（只作用于收入交易）
            new SeedRule("工资", "工资"),
            new SeedRule("薪资", "工资"),
            new SeedRule("奖金", "工资"),
            new SeedRule("代发", "工资"),
            new SeedRule("退款", "退款"),
            new SeedRule("余额宝", "理财收益"),
            new SeedRule("收益", "理财收益"),
            new SeedRule("利息", "理财收益"),
            new SeedRule("分红", "理财收益"),
            new SeedRule("基金", "理财收益"),
            new SeedRule("转账", "转账收入"),
            new SeedRule("收款", "转账收入"),
            new SeedRule("微信红包", "转账收入"),
            new SeedRule("红包", "转账收入"),
            new SeedRule("报销", "其他收入"),
            new SeedRule("返现", "其他收入"),
            new SeedRule("佣金", "其他收入")
    );
}
