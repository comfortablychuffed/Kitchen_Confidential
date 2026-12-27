# Setup files

A setup file is a list of what's in the kitchen, as a CSV (a plain table). The app reads one from **Kitchen, Open a setup file**, from **More, Open a setup file**, or when one is shared to it. Everything can be looked over and fixed before it's added.

**More, Save the kitchen as a list** writes the same format.

## Getting one made from a video or photos

Go along the shelves slowly, one shelf at a time, with labels facing the camera where you can. Open the fridge, the freezer and the spice drawer too. Then send the video or photos with this:

> Make a setup file for my kitchen app from this. List every food you can see, one line each, as a CSV file with these columns:
>
> `name,counts_as,size,count,left,place,expires,opened,note`
>
> - name: what the package says, with the brand
> - counts_as: the plain food a recipe would call it, like "chicken broth" or "black beans"
> - size: of one full package, like "15 oz", "1 gal", "12 count"
> - count: how many of the same
> - left: how full it is, like "half" or "80%". Leave it empty when it's full or sealed.
> - place: pantry, fridge or freezer
> - expires: a date you can read, like 2027-03-14. Leave it empty if you can't read one. Don't guess.
> - opened: yes, or empty
> - note: "unsure" and why, when you're not certain what something is
>
> Food only, no household things. Leave a size empty rather than guess it. Give me the file to download.

Save the file on the phone and share it to Kitchen Confidential, or open it from the app.

## The columns

Only `name` is needed. The order doesn't matter, and columns the app doesn't know are skipped.

| Column | Means | Examples | When it's empty |
| --- | --- | --- | --- |
| `name` | What it is | `Swanson Chicken Broth` | The line is skipped |
| `counts_as` | The plain food recipes use | `chicken broth` | Worked out from the name, or asked |
| `size` | One full package | `32 oz`, `1.5 lb`, `18 count`, `2 L` | The usual size |
| `count` | How many | `3` | 1 |
| `left` | How full | `half`, `3/4`, `60%`, `almost empty` | Full |
| `place` | Where it's kept | `pantry`, `fridge`, `freezer` | Where that food usually goes |
| `expires` | Best by | `2027-03-14`, `3/14/27`, `Mar 2027`, `2 weeks` | The usual time for that food |
| `opened` | Opened already | `yes` | No |
| `note` | Anything | `unsure: label turned away` | |
| `barcode` | The numbers under the bars | `051000012517` | |
| `price`, `store` | What it cost, and where | `2.49`, `Safeway` | |

```csv
name,counts_as,size,count,left,place,expires,opened,note
Swanson Chicken Broth,chicken broth,32 oz,3,,pantry,,,
Whole milk,milk,1 gal,1,half,fridge,2027-01-08,yes,
Elk burger,ground venison,1 lb,8,,freezer,,,
Paprika,paprika,2 oz,1,3/4,pantry,,,
```
