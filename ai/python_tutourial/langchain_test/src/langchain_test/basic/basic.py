from langchain_openai import ChatOpenAI
from langchain_core.language_models import BaseChatModel

import os

def build_chat_model( *,
    model: str = "agnes-2.5-flash",
    temperature: float = 0.0,
    streaming: bool = False,
    scripted: list[str] | None = None,) -> BaseChatModel:
        base_url = os.getenv("AGNES_BASE_URL", "https://apihub.agnes-ai.com/v1")
        api_key = os.getenv("AGNES_API_KEY","sk-JPIHxsZKulPYjtoQlFff4ZXtVpl15wYtcMgqiven7XqB9Avh")
        return ChatOpenAI(
            model=model, temperature=temperature, streaming=streaming,
            api_key=api_key, base_url=base_url, timeout=30,
        )

def call_llm(question:str)->str:
      resp = build_chat_model().invoke(question);
      print(f"返回结构：{resp}")
      return resp.content


if __name__== "__main__":
    print(call_llm("一句话解释langchain"))
