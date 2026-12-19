**我们欢迎所有贡献者。遇到问题请提issues（当然，本人学务繁忙，不保证及时回复，也不保证一定有能力修好）**

#适用于某个动漫游戏4.8版本的开源服务端#

开始游玩：

1 - 克隆本仓库

'''

git clone https://github.com/cnwhhaha/Grasscutter_4_8_0.git

'''

2 - 编译得到可执行文件(对于Windows，请使用gradlew.bat）

'''

gradlew jar

'''

3 - 下载游戏本体

链接：https://github.com/cnwhhaha/GenshinRepository/blob/main/Version%204.8.0.md

4 - 下载启动器

链接：https://github.com/Grasscutters/Cultivation

5 - 在Cultivation中，服务器地址设为127.0.0.1，端口为8088。填写好游戏路径

6 - 启动服务器：(必须后加debug参数，不然有bug）

'''

java -jar /path/to/your/grasscutter_<version>.jar -debug=all

'''

7 - 启动！


鸣谢：

https://github.com/1F1FC/LunaGC_4.8.0
https://github.com/Grasscutters/
https://chatglm.cn/
https://deepseek.com/
https://chatgpt.com/
https://claude.ai/
https://github.com/Grasscutters/Grasscutter/issues/2559
