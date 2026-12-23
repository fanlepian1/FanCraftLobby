// Orthographic box renderer for the FanCraftLobby short. Units are world-space blocks.
#include <algorithm>
#include <cmath>
#include <cstdint>
#include <vector>
using namespace std;

struct Vec {
    float x,y,z;
    Vec operator+(Vec b) const {return {x+b.x,y+b.y,z+b.z};}
    Vec operator-(Vec b) const {return {x-b.x,y-b.y,z-b.z};}
    Vec operator*(float s) const {return {x*s,y*s,z*s};}
    float dot(Vec b) const {return x*b.x+y*b.y+z*b.z;}
};
struct Box {Vec center,axis[3]; float rgb,light;};
struct View {
    Vec right,up,eye;
    int w,h;
    float scale;
    View(float yaw,float pitch,int w,int h,float span):w(w),h(h),scale(w/span){
        float s=sin(yaw),c=cos(yaw),p=sin(pitch),q=cos(pitch);
        right={c,0,-s}; up={-p*s,q,-p*c}; eye={s*q,p,c*q};
    }
    Vec pos(Vec a) const {return {w*.5f+scale*right.dot(a),h*.5f-scale*up.dot(a),scale*eye.dot(a)};}
    Vec world(int x,int y,float z) const {
        return (right*(x+.5f-w*.5f)+up*(h*.5f-y-.5f)+eye*z)*(1/scale);
    }
};
struct Face {Vec slope,base; float diffuse,emission;};
constexpr int S=1536;
struct Renderer {
    View cam,sun;
    vector<float> depth,shadow;
    vector<int> id;
    vector<Face> faces;
    Renderer(int w,int h,float span,float yaw,float pitch):
        cam(yaw,pitch,w,h,span),sun(-.75f,1.02f,S,S,span*1.45f),
        depth(w*h,-1e6f),shadow(S*S,-1e6f),id(w*h,-1){}
    // Scan-convert a parallelogram by clipping its four edges to each scanline.
    void quad(Vec a, Vec b, Vec c, Vec n, const View &v, bool light){
        Vec p[]={a,b,b+c-a,c};
        float lo=p[0].y,hi=lo;
        for(Vec u:p){lo=min(lo,u.y); hi=max(hi,u.y);}
        float sx=-n.dot(v.right)/n.dot(v.eye),sy=n.dot(v.up)/n.dot(v.eye);
        auto &d=light?shadow:depth;
        int k=int(faces.size())-1;
        for(int y=max(0,int(ceil(lo-.5f)));y<min(v.h,int(ceil(hi-.5f)));++y){
            float l=v.w,r=0;
            for(int j=0;j<4;++j){
                Vec u=p[j],t=p[(j+1)%4];
                if((u.y>y+.5f)==(t.y>y+.5f))continue;
                float x=u.x+(t.x-u.x)*((y+.5f-u.y)/(t.y-u.y));
                l=min(l,x); r=max(r,x);
            }
            float z=a.z+sy*(y+.5f-a.y);
            for(int x=max(0,int(ceil(l-.5f)));x<min(v.w,int(ceil(r-.5f)));++x){
                int i=y*v.w+x;
                float zz=z+sx*(x+.5f-a.x);
                if(zz>d[i]){d[i]=zz;if(!light)id[i]=k;}
            }
        }
    }
    void draw(const Box &b,bool light){
        auto &v=light?sun:cam;
        int col=int(b.rgb);
        for(int j=0;j<3;++j){
            Vec m=b.axis[j],u=b.axis[(j+1)%3],t=b.axis[(j+2)%3];
            if(m.dot(v.eye)<0)m=m*(-1);
            Vec n=m*(1/sqrt(m.dot(m)));
            if(n.dot(v.eye)<.0001f)continue;
            if(!light){
                Vec color={float(col>>16),float((col>>8)&255),float(col&255)};
                float d=max(0.f,n.dot(sun.eye));
                faces.push_back({{n.dot(cam.right),-n.dot(cam.up),n.dot(cam.eye)},
                    color*(.76f+.14f*n.y+.065f*n.z),d,b.light});
            }
            Vec a=b.center+m-u-t;
            quad(v.pos(a),v.pos(a+u*2),v.pos(a+t*2),n,v,light);
        }
    }
    Vec shade(int x,int y,int k){
        const Face &f=faces[k];
        float z=depth[y*cam.w+x];
        float occ=0;
        // Screen-space contact shading, sampled around the visible surface.
        for(int j=0;j<16;++j){
            static constexpr int offsets[][2]={{2,3},{-3,2},{-2,-3},{3,-2},
                {8,1},{-1,8},{-8,-1},{1,-8},{12,11},{-11,12},{-12,-11},{11,-12},
                {-31,9},{-9,-31},{31,-9},{9,31}};
            int a=offsets[j][0],b=offsets[j][1];
            if(x+a<0 || x+a>=cam.w || y+b<0 || y+b>=cam.h)continue;
            float dz=depth[(y+b)*cam.w+x+a]-z;
            if(abs(dz)>80)continue;
            float dot=f.slope.dot({float(a),float(b),dz});
            if(dot>.5f)occ+=dot/(sqrt(float(a*a+b*b)+dz*dz)+.1f)*(1-abs(dz)/85);
        }
        float illum=0;
        if(f.diffuse>.01f){
            Vec p=sun.pos(cam.world(x,y,z));
            int u=int(p.x),v=int(p.y);
            if(u>2&&v>2&&u<S-3&&v<S-3){
                for(int a=-2;a<=2;a++)for(int b=-2;b<=2;b++)
                    illum+=shadow[(v+b)*S+u+a]<p.z+3.3f/f.diffuse;
            }
            illum*=f.diffuse*.0175f;
        }
        Vec base=f.base;
        float ambient=1-min(.48f,occ*.054f);
        Vec lit={base.x*(.91f+illum*1.35f),base.y*(.98f+illum),base.z*(1.13f+illum*.52f)};
        return lit*(ambient*(1-f.emission))+(base*1.55f+Vec{18,18,18})*f.emission+Vec{3,3,9};
    }
};
extern "C" __declspec(dllexport) void render(Box *boxes,int count,unsigned char *out,int w,int h,
        float span,float yaw,float pitch,float cy){
    Renderer r(w*2,h*2,span,yaw,pitch);
    for(int j=0;j<count;j++){
        boxes[j].center.y-=cy;
        r.draw(boxes[j],true);
        r.draw(boxes[j],false);
    }
    for(int y=0;y<h;y++)for(int x=0;x<w;x++){
        int i=(y*2)*w*2+x*2,n=0;
        Vec c={};
        for(int a:{0,1,2*w,2*w+1}){
            int k=r.id[i+a]; if(k<0)continue;
            int m=1;
            if(!a && k==r.id[i+1] && k==r.id[i+w*2] && k==r.id[i+w*2+1])m=4;
            c=c+r.shade(x*2+(a%2),y*2+(a>=2*w),k)*m;
            n+=m;if(m==4)break;
        }
        if(!n){out+=4;continue;}
        *out++=min(255.f,c.x/n); *out++=min(255.f,c.y/n); *out++=min(255.f,c.z/n);
        *out++=(255*n+2)/4;
    }
}
