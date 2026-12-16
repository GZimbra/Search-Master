"""Gera Assets/SearchMaster.ico e Assets/logo.png (anéis vermelhos + núcleo branco, como no Android)."""
import sys
from pathlib import Path
from PIL import Image, ImageDraw, ImageFilter

S = 1024


def logo(size: int = S) -> Image.Image:
    img = Image.new("RGBA", (S, S), (0, 0, 0, 0))
    d = ImageDraw.Draw(img)
    c = S / 2
    # Fundo arredondado preto.
    d.rounded_rectangle([24, 24, S - 24, S - 24], radius=220, fill=(10, 10, 10, 255))
    # Brilho vermelho.
    glow = Image.new("RGBA", (S, S), (0, 0, 0, 0))
    g = ImageDraw.Draw(glow)
    g.ellipse([c - 300, c - 300, c + 300, c + 300], fill=(200, 16, 46, 200))
    glow = glow.filter(ImageFilter.GaussianBlur(90))
    img = Image.alpha_composite(img, glow)
    d = ImageDraw.Draw(img)
    # Núcleo.
    d.ellipse([c - 190, c - 190, c + 190, c + 190], fill=(110, 10, 22, 255))
    # Arcos.
    w = 34
    d.arc([c - 360, c - 360, c + 360, c + 360], start=200, end=60, fill=(255, 30, 45, 255), width=w)
    d.arc([c - 360, c - 360, c + 360, c + 360], start=130, end=200, fill=(255, 235, 235, 255), width=w)
    d.arc([c - 270, c - 270, c + 270, c + 270], start=20, end=150, fill=(255, 92, 77, 255), width=w - 8)
    d.arc([c - 200, c - 200, c + 200, c + 200], start=-30, end=80, fill=(255, 255, 255, 230), width=w - 14)
    d.ellipse([c - 70, c - 70, c + 70, c + 70], fill=(255, 255, 255, 255))
    return img.resize((size, size), Image.LANCZOS)


def main(out: Path) -> None:
    out.mkdir(parents=True, exist_ok=True)
    big = logo()
    big.resize((256, 256), Image.LANCZOS).save(out / "logo.png")
    big.save(out / "SearchMaster.ico", sizes=[(16, 16), (24, 24), (32, 32), (48, 48), (64, 64), (128, 128), (256, 256)])


if __name__ == "__main__":
    main(Path(sys.argv[1]))
