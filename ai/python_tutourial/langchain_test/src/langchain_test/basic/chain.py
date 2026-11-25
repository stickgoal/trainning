from langchain_core.prompts import ChatPromptTemplate
from langchain_test.basic.basic import build_chat_model
from langchain_core.output_parsers import StrOutputParser

def main():
    template = ChatPromptTemplate.from_template(
        "你是一个万能概念解释大师，能够用一句话解释如何概念。请解释 {topic}"
    )
    model = build_chat_model()
    chain = template | model | StrOutputParser()
    result = chain.invoke({"topic","量子力学"})
    print(f"调用结果：{result}")

if __name__ == "__main__":
    main()