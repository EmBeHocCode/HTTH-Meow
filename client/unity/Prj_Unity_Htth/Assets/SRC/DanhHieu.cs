using System.Collections;
using System.Collections.Generic;

using UnityEngine;

public class DanhHieu
{
    public int id;
    public int id_image;
    public string name;
    public int frame;
    public List<MainInfoItem> option = new List<MainInfoItem>();
    public sbyte so_huu = 0;
    public long time = mSystem.currentTimeMillis();
    // public mImage image;
     public static Dictionary<short, mImage> find_icon = new Dictionary<short, mImage>();


    public DanhHieu(int id, int frame)
    {
        this.id = id;
        this.frame = frame;
    }
    public DanhHieu(int id, string name, int id_img, int frame)
    {
        this.id = id;
        this.name = name;
        this.id_image = id_img;
        this.frame = frame;
    }
    public void paint(mGraphics g, int x, int y)
    {
        mImage  imageAll3 = get_Image_Frame((short)id);
        if (imageAll3 != null)
        {
            int w = imageAll3.image.getHeight() / frame;

            g.drawRegion(imageAll3.image, 0, GameCanvas.gameTickChia4 % frame * (w /  mGraphics.zoomLevel), imageAll3.image.getWidth(), w /  mGraphics.zoomLevel, 0, x + 
             imageAll3.image.getWidth() /  ( mGraphics.zoomLevel == 3 ? mGraphics.zoomLevel:( mGraphics.zoomLevel==4 ? 3: 4)) +( mGraphics.zoomLevel==4 ? 10: 0), y, 3);

        }else{
            if(mSystem.currentTimeMillis() - time > 0){
                GlobalService.gI().danhhieu((sbyte)3, id, (sbyte)0);
                time = mSystem.currentTimeMillis();
            }
        }

    }
     public static mImage get_Image_Frame(short id)
    {
        if(find_icon.ContainsKey(id))
        {
            return find_icon[id];
        }
        return null;
    }
     public static void add_Image_Frame(short id, mImage image)
    {
        if(!find_icon.ContainsKey(id))
        {
            find_icon.Add(id, image);
        }else
        {
            find_icon[id] = image;
        }
    }
}
