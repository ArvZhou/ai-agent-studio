package com.agentstudio.finxscope.intent;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Built-in financial dictionary (company aliases, term normalization, finance cues).
 * A production deployment can replace this with a domain dictionary service.
 */
public final class FinancialDictionary {

    private static final Map<String, String> COMPANY_ALIASES = buildCompanyAliases();

    private static final Map<String, String> TERM_NORMALIZATION = buildTerms();

    private FinancialDictionary() {
    }

    public static Map<String, String> companyAliases() {
        return COMPANY_ALIASES;
    }

    public static List<Map.Entry<String, String>> aliasEntriesLongestFirst() {
        List<Map.Entry<String, String>> entries = new ArrayList<>(COMPANY_ALIASES.entrySet());
        entries.sort(Comparator.comparingInt((Map.Entry<String, String> e) -> e.getKey().length()).reversed());
        return entries;
    }

    public static Map<String, String> termNormalization() {
        return TERM_NORMALIZATION;
    }

    private static Map<String, String> buildCompanyAliases() {
        Map<String, String> aliases = new LinkedHashMap<>();
        putAlias(aliases, "贵州茅台", "贵州茅台(600519)");
        putAlias(aliases, "茅台", "贵州茅台(600519)");
        putAlias(aliases, "宁德时代", "宁德时代(300750)");
        putAlias(aliases, "宁德", "宁德时代(300750)");
        putAlias(aliases, "比亚迪", "比亚迪(002594)");
        putAlias(aliases, "招商银行", "招商银行(600036)");
        putAlias(aliases, "招行", "招商银行(600036)");
        putAlias(aliases, "中国平安", "中国平安(601318)");
        putAlias(aliases, "平安银行", "平安银行(000001)");
        putAlias(aliases, "五粮液", "五粮液(000858)");
        putAlias(aliases, "隆基绿能", "隆基绿能(601012)");
        putAlias(aliases, "长江电力", "长江电力(600900)");
        putAlias(aliases, "工商银行", "工商银行(601398)");
        putAlias(aliases, "建设银行", "建设银行(601939)");
        putAlias(aliases, "中芯国际", "中芯国际(688981)");
        putAlias(aliases, "腾讯", "腾讯控股(00700.HK)");
        putAlias(aliases, "阿里巴巴", "阿里巴巴(09988.HK)");
        putAlias(aliases, "阿里", "阿里巴巴(09988.HK)");
        putAlias(aliases, "沪深300", "沪深300指数(000300)");
        putAlias(aliases, "上证指数", "上证指数(000001)");
        putAlias(aliases, "创业板指", "创业板指(399006)");
        return aliases;
    }

    private static void putAlias(Map<String, String> aliases, String alias, String canonical) {
        aliases.put(alias, canonical);
    }

    private static Map<String, String> buildTerms() {
        Map<String, String> terms = new LinkedHashMap<>();
        terms.put("年涨", "年度涨幅");
        terms.put("月涨", "月度涨幅");
        terms.put("周涨", "周度涨幅");
        terms.put("年跌", "年度跌幅");
        terms.put("月跌", "月度跌幅");
        terms.put("周跌", "周度跌幅");
        terms.put("亏了多少", "亏损情况");
        terms.put("赚了多少", "收益情况");
        return terms;
    }
}
