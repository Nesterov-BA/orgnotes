from pathlib import Path


output = Path(__file__).parent / "vault" / "cases" / "big.org"
sections = [
    f"* Раздел {index:03d}\nДлинная тестовая заметка с Unicode 😀 и формулой $x_{index}$.\n"
    for index in range(1, 401)
]
output.write_bytes(("#+TITLE: Длинная заметка\n\n" + "\n".join(sections)).encode("utf-8"))
