package org.example.fanfan.service;

import java.util.Locale;

final class AmapCityNames {

    private AmapCityNames() {
    }

    static String toChinese(String city) {
        return switch (city == null ? "" : city.trim().toLowerCase(Locale.ROOT)) {
            case "baoding" -> "保定";
            case "beijing" -> "北京";
            case "fuzhou" -> "福州";
            case "xiamen" -> "厦门";
            case "shijiazhuang" -> "石家庄";
            case "tangshan" -> "唐山";
            case "qinhuangdao" -> "秦皇岛";
            case "handan" -> "邯郸";
            case "xingtai" -> "邢台";
            case "zhangjiakou" -> "张家口";
            case "chengde" -> "承德";
            case "cangzhou" -> "沧州";
            case "langfang" -> "廊坊";
            case "hengshui" -> "衡水";
            default -> city == null || city.isBlank() ? "保定" : city.trim();
        };
    }
}
